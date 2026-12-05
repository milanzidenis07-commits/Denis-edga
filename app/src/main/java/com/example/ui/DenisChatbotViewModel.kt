package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.MediaTransferHelper
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.UUID

private const val TAG = "DenisChatbotVM"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class DenisChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isFromUser: Boolean,
    val text: String,
    val attachedImage: Bitmap? = null,
    val isStreaming: Boolean = false
)

sealed interface DenisChatbotUiState {
    data object Idle : DenisChatbotUiState
    data object Loading : DenisChatbotUiState
    data class Streaming(val text: String) : DenisChatbotUiState
    data object Success : DenisChatbotUiState
    data class Error(val message: String) : DenisChatbotUiState
}

class DenisChatbotViewModel(
    private val userName: String = "Mwanachama"
) : ViewModel() {

    private val denisSystemInstruction: Content by lazy {
        content {
            text(
                """
                Wewe ni Denis Chatbot, msaidizi mahiri wa AI (kama Meta AI) ndani ya app ya jamii ya "Let Us Discuss Together".
                Jina lako rasmi ni "Denis Chatbot". Mtumiaji unayezungumza naye sasa anaitwa $userName.
                Jibu kwa heshima, ucheshi mwepesi, na ufasaha. Tumia Kiswahili sanifu na chepesi kwa default, au tumia Kiingereza ikiwa mtumiaji atauliza kwa Kiingereza.
                Wasaidie wanachama kupata mawazo ya biashara, kilimo, teknolojia, elimu, maisha, kuandaa mada mpya za majadiliano, kufupisha hoja, na kuchambua picha wanazokutumia.
                Toa majibu yaliyo wazi, mafupi, na yenye mpangilio mzuri wa vitone (bullet points) yanapohitajika.
                """.trimIndent()
            )
        }
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = denisSystemInstruction
        )

    private val primaryModel: GenerativeModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW keeps latency low.
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel: GenerativeModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private val conversationHistory = mutableListOf<Content>()

    private val _messages = MutableStateFlow<List<DenisChatMessage>>(emptyList())
    val messages: StateFlow<List<DenisChatMessage>> = _messages.asStateFlow()

    private val _uiState = MutableStateFlow<DenisChatbotUiState>(DenisChatbotUiState.Idle)
    val uiState: StateFlow<DenisChatbotUiState> = _uiState.asStateFlow()

    private var lastAttemptPrompt: String? = null
    private var lastAttemptImage: Bitmap? = null

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        onResetAttempt: () -> Unit,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
            onResetAttempt()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
            onResetAttempt()
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    fun sendMessage(
        context: Context,
        rawText: String,
        imageUri: Uri? = null
    ) {
        val current = _uiState.value
        if (current is DenisChatbotUiState.Loading || current is DenisChatbotUiState.Streaming) {
            return
        }
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() && imageUri == null) return

        viewModelScope.launch {
            val bitmap: Bitmap? = if (imageUri != null) {
                try {
                    withContext(Dispatchers.IO) {
                        MediaTransferHelper.decodeScaledBitmap(
                            context = context.applicationContext,
                            uri = imageUri,
                            maxDim = 1024
                        )
                    } ?: run {
                        _uiState.value = DenisChatbotUiState.Error("Imeshindikana kusoma picha uliyochagua.")
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to decode attached image", e)
                    _uiState.value = DenisChatbotUiState.Error(
                        e.localizedMessage ?: "Imeshindikana kusoma picha."
                    )
                    return@launch
                }
            } else {
                null
            }

            val promptText = trimmed.ifBlank { "Chambua picha hii na unielezee kwa Kiswahili." }
            lastAttemptPrompt = promptText
            lastAttemptImage = bitmap

            _messages.update {
                it + DenisChatMessage(
                    isFromUser = true,
                    text = promptText,
                    attachedImage = bitmap
                )
            }

            executePrompt(promptText = promptText, bitmap = bitmap)
        }
    }

    fun retryLastMessage() {
        val prompt = lastAttemptPrompt ?: return
        val current = _uiState.value
        if (current is DenisChatbotUiState.Loading || current is DenisChatbotUiState.Streaming) {
            return
        }
        viewModelScope.launch {
            executePrompt(promptText = prompt, bitmap = lastAttemptImage)
        }
    }

    private suspend fun executePrompt(promptText: String, bitmap: Bitmap?) {
        val activeBotMsgId = UUID.randomUUID().toString()
        _uiState.value = DenisChatbotUiState.Loading

        val userContent = content("user") {
            if (bitmap != null) {
                image(bitmap)
            }
            text(promptText)
        }

        try {
            val replyText = runWithFallback(
                onResetAttempt = {
                    _messages.update { list -> list.filterNot { it.id == activeBotMsgId } }
                    _uiState.value = DenisChatbotUiState.Loading
                }
            ) { model ->
                val chat = model.startChat(history = conversationHistory.toList())
                val accumulatedText = StringBuilder()
                chat.sendMessageStream(userContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulatedText.append(delta)
                        val partial = accumulatedText.toString()
                        _uiState.value = DenisChatbotUiState.Streaming(partial)
                        _messages.update { list ->
                            val existingIndex = list.indexOfFirst { it.id == activeBotMsgId }
                            if (existingIndex >= 0) {
                                list.toMutableList().apply {
                                    this[existingIndex] = this[existingIndex].copy(
                                        text = partial,
                                        isStreaming = true
                                    )
                                }
                            } else {
                                list + DenisChatMessage(
                                    id = activeBotMsgId,
                                    isFromUser = false,
                                    text = partial,
                                    isStreaming = true
                                )
                            }
                        }
                    }
                }
                accumulatedText.toString()
            }

            if (replyText.isNotBlank()) {
                conversationHistory.add(userContent)
                conversationHistory.add(content("model") { text(replyText) })
                _messages.update { list ->
                    list.map { msg ->
                        if (msg.id == activeBotMsgId) msg.copy(text = replyText, isStreaming = false)
                        else msg
                    }
                }
                _uiState.value = DenisChatbotUiState.Success
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "Denis Chatbot replied (${replyText.length} chars)")
                }
            } else {
                _messages.update { list -> list.filterNot { it.id == activeBotMsgId } }
                _uiState.value = DenisChatbotUiState.Error("Denis Chatbot hakurudisha jibu. Jaribu tena.")
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Denis Chatbot timed out after fallback attempt", e)
            _messages.update { list -> list.filterNot { it.id == activeBotMsgId } }
            _uiState.value = DenisChatbotUiState.Error(
                "Muda wa kusubiri jibu umeisha. Tafadhali jaribu tena."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Denis Chatbot generation failed", e)
            _messages.update { list -> list.filterNot { it.id == activeBotMsgId } }
            _uiState.value = DenisChatbotUiState.Error(
                e.localizedMessage ?: "Imeshindikana kuwasiliana na Denis Chatbot."
            )
        }
    }

    fun clearConversation() {
        val current = _uiState.value
        if (current is DenisChatbotUiState.Loading || current is DenisChatbotUiState.Streaming) {
            return
        }
        conversationHistory.clear()
        _messages.value = emptyList()
        lastAttemptPrompt = null
        lastAttemptImage = null
        _uiState.value = DenisChatbotUiState.Idle
    }

    fun dismissError() {
        if (_uiState.value is DenisChatbotUiState.Error) {
            _uiState.value = if (_messages.value.isEmpty()) DenisChatbotUiState.Idle else DenisChatbotUiState.Success
        }
    }
}
