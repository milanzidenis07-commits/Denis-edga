package com.example.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DiscussionMessage
import com.example.data.DiscussionRepository
import com.example.data.DiscussionTopic
import com.example.data.MediaTransferHelper
import com.example.data.Membership
import com.example.data.PaymentChannel
import com.example.data.PaymentRequest
import com.example.data.PreparedMedia
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class DiscussViewModel(
    private val repository: DiscussionRepository,
    val currentUserId: String,
    val currentUserName: String,
    val currentUserEmail: String,
    val isAdmin: Boolean
) : ViewModel() {

    private val _selectedTopic = MutableStateFlow<DiscussionTopic?>(null)
    val selectedTopic: StateFlow<DiscussionTopic?> = _selectedTopic.asStateFlow()

    private val _selectedCategory = MutableStateFlow("Zote")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private val _isSendingMessage = MutableStateFlow(false)
    val isSendingMessage: StateFlow<Boolean> = _isSendingMessage.asStateFlow()

    val fallbackControlNumber: String = repository.generateControlNumber(currentUserId)

    init {
        viewModelScope.launch {
            repository.ensureMembershipInitialized(
                userId = currentUserId,
                displayName = currentUserName,
                isAdmin = isAdmin
            ).onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Imeshindikana kuanzisha wasifu."
            }
        }
    }

    val membershipState: StateFlow<UiState<Membership?>> = repository.observeMembership(currentUserId)
        .map<Membership?, UiState<Membership?>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing membership", rootError)
            emit(UiState.Error(rootError.message ?: "Imeshindikana kupakia hali ya uanachama."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val topicsState: StateFlow<UiState<List<DiscussionTopic>>> = repository.observeTopics()
        .map<List<DiscussionTopic>, UiState<List<DiscussionTopic>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing topics", rootError)
            emit(UiState.Error(rootError.message ?: "Imeshindikana kupakia mada."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val userPaymentsState: StateFlow<UiState<List<PaymentRequest>>> =
        repository.observeUserPaymentRequests(currentUserId)
            .map<List<PaymentRequest>, UiState<List<PaymentRequest>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing user payments", rootError)
                emit(UiState.Error(rootError.message ?: "Imeshindikana kupakia maombi ya malipo."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val adminPaymentsState: StateFlow<UiState<List<PaymentRequest>>> =
        if (isAdmin) {
            repository.observeAllPaymentRequestsForAdmin()
                .map<List<PaymentRequest>, UiState<List<PaymentRequest>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing admin payments", rootError)
                    emit(UiState.Error(rootError.message ?: "Imeshindikana kupakia maombi ya malipo."))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = UiState.Loading
                )
        } else {
            MutableStateFlow(UiState.Success(emptyList()))
        }

    val messagesState: StateFlow<UiState<List<DiscussionMessage>>> =
        combine(_selectedTopic, membershipState) { topic, memUi ->
            val mem = (memUi as? UiState.Success)?.data
            val key = mem?.groupKey ?: ""
            val hasAccess = isAdmin || (mem?.hasActiveAccess == true)
            Triple(topic, key, hasAccess)
        }.flatMapLatest { (topic, groupKey, hasAccess) ->
            if (topic == null || !hasAccess || (!isAdmin && groupKey.length < 12)) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(topic.id, groupKey, isAdmin)
                    .map<List<DiscussionMessage>, UiState<List<DiscussionMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing messages", rootError)
                        emit(UiState.Error(rootError.message ?: "Imeshindikana kupakia ujumbe."))
                    }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    fun openTopic(topic: DiscussionTopic?) {
        _selectedTopic.value = topic
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun submitPayment(
        phoneNumber: String,
        channel: PaymentChannel,
        transactionRef: String,
        controlNumber: String
    ) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                val res = repository.submitPaymentRequest(
                    userId = currentUserId,
                    userName = currentUserName,
                    userEmail = currentUserEmail,
                    phoneNumber = phoneNumber,
                    channel = channel,
                    transactionRef = transactionRef,
                    controlNumber = controlNumber
                )
                res.onSuccess { msg ->
                    _statusBanner.value = msg
                }.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Imeshindikana kutuma uthibitisho."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Kosa la kuwasilisha malipo."
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun regenerateControlNumber() {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                repository.regenerateControlNumber(currentUserId, currentUserName)
                    .onSuccess { newCn ->
                        _statusBanner.value = "Control Number mpya imetengenezwa: $newCn"
                    }
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Imeshindikana kutengeneza Control Number."
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun checkControlNumberStatus(controlNumber: String) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                repository.checkControlNumberPaymentStatus(controlNumber)
                    .onSuccess { msg -> _statusBanner.value = msg }
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Imeshindikana kukagua malipo."
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun redeemJoinCode(enteredCode: String, onJoined: () -> Unit) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                repository.redeemJoinCode(currentUserId, enteredCode)
                    .onSuccess {
                        _statusBanner.value = "Karibu! Join Code imekubaliwa — sasa una access ya group."
                        onJoined()
                    }
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Join Code haijakubalika."
                    }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun reviewPayment(request: PaymentRequest, approve: Boolean, note: String = "") {
        if (!isAdmin || _isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                repository.reviewPaymentRequest(request, approve, note)
                    .onSuccess {
                        _statusBanner.value = if (approve) {
                            "Malipo yamethibitishwa na Join Code imetumwa kwa ${request.userName}!"
                        } else {
                            "Ombi la ${request.userName} limekataliwa."
                        }
                    }
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Imeshindikana kuhakiki malipo."
                    }
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun createTopic(title: String, description: String, category: String, onCreated: () -> Unit) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                repository.createTopic(currentUserId, currentUserName, title, description, category)
                    .onSuccess {
                        _statusBanner.value = "Mada mpya imeongezwa!"
                        onCreated()
                    }
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Imeshindikana kuunda mada."
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Hitilafu kwenye kuunda mada."
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun sendMessage(
        context: Context,
        topicId: String,
        text: String,
        replyToSender: String = "",
        replyToSnippet: String = "",
        attachedMediaUri: Uri? = null,
        attachedIsVideo: Boolean = false,
        onSent: () -> Unit
    ) {
        if (_isSendingMessage.value) return
        val mem = (membershipState.value as? UiState.Success)?.data
        val groupKey = mem?.groupKey ?: ""
        if (groupKey.length < 12) {
            _statusBanner.value = "Lipia TZS 500 kwanza ili kutuma ujumbe."
            return
        }
        viewModelScope.launch {
            _isSendingMessage.value = true
            try {
                val preparedMedia: PreparedMedia? = if (attachedMediaUri != null) {
                    if (attachedIsVideo) {
                        MediaTransferHelper.prepareVideoFromUri(context, attachedMediaUri)
                    } else {
                        MediaTransferHelper.prepareImageFromUri(context, attachedMediaUri)
                    }
                } else null

                repository.sendMessage(
                    topicId = topicId,
                    userId = currentUserId,
                    senderName = currentUserName,
                    text = text,
                    replyToSender = replyToSender,
                    replyToSnippet = replyToSnippet,
                    groupKey = groupKey,
                    preparedMedia = preparedMedia
                ).onSuccess { uploadedMediaId ->
                    if (preparedMedia != null && uploadedMediaId.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val cacheFile = MediaTransferHelper.getCacheFile(
                                    context.applicationContext,
                                    uploadedMediaId,
                                    preparedMedia.mimeType
                                )
                                cacheFile.writeBytes(preparedMedia.bytes)
                            }
                        }
                    }
                    onSent()
                }.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Imeshindikana kutuma ujumbe."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusBanner.value = e.localizedMessage ?: "Hitilafu ya kutuma picha au video."
            } finally {
                _isSendingMessage.value = false
            }
        }
    }

    suspend fun loadMediaFile(context: Context, mediaId: String, mimeType: String): Result<File> {
        val mem = (membershipState.value as? UiState.Success)?.data
        val groupKey = mem?.groupKey ?: ""
        return repository.fetchMediaFile(
            context = context.applicationContext,
            mediaId = mediaId,
            mimeType = mimeType,
            groupKey = groupKey,
            isAdmin = isAdmin
        )
    }

    fun likeMessage(topicId: String, messageId: String) {
        viewModelScope.launch {
            repository.likeMessage(topicId, messageId)
                .onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Imeshindikana kupenda ujumbe."
                }
        }
    }

    private companion object {
        const val TAG = "DiscussVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
