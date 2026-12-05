package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

object PaymentConstants {
    const val CONTRIBUTION_TZS = 500L
    const val AIRTEL_LIPA_NUMBER = "327714396"
    const val TIGO_LIPA_NUMBER = "179212374"
    const val MERCHANT_NAME = "DENIS MILANZI"
    const val ADMIN_EMAIL = "milanzidenis07@gmail.com"
    const val DEFAULT_GROUP_KEY = "LUDT-VIP500-DAR-2026"
}

enum class PaymentChannel(
    val wireValue: String,
    val labelSw: String,
    val targetNumber: String,
    val subtitleSw: String
) {
    AIRTEL_LIPA(
        wireValue = "airtel_lipa",
        labelSw = "Airtel Money Lipa Namba",
        targetNumber = PaymentConstants.AIRTEL_LIPA_NUMBER,
        subtitleSw = "Piga *150*60# > Lipa Bili > Lipa Namba ${PaymentConstants.AIRTEL_LIPA_NUMBER} (${PaymentConstants.MERCHANT_NAME})"
    ),
    TIGO_LIPA(
        wireValue = "tigo_lipa",
        labelSw = "Tigo Pesa (Mixx by Yas)",
        targetNumber = PaymentConstants.TIGO_LIPA_NUMBER,
        subtitleSw = "Piga *150*01# > Lipa kwa Simu > Namba ${PaymentConstants.TIGO_LIPA_NUMBER} (${PaymentConstants.MERCHANT_NAME})"
    ),
    CONTROL_NUMBER(
        wireValue = "control_number",
        labelSw = "Control Number (Mtandao Wowote)",
        targetNumber = "",
        subtitleSw = "Lipa TZS 500 kupitia M-Pesa, Tigo Pesa, Airtel Money, Halopesa au Benki kwa Control Number yako"
    );

    companion object {
        fun fromWire(raw: String): PaymentChannel =
            entries.firstOrNull { it.wireValue == raw } ?: AIRTEL_LIPA
    }
}

object TopicCategories {
    val ALL = listOf(
        "Zote",
        "Biashara",
        "Teknolojia",
        "Kilimo",
        "Elimu & Kazi",
        "Afya & Maisha",
        "Jamii"
    )
    val CREATABLE = ALL.drop(1)
}

@Keep
@IgnoreExtraProperties
data class Membership(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val controlNumber: String = "",
    val status: String = "unpaid",
    val amountTzs: Long = 0L,
    val paymentChannel: String = "",
    val lastReference: String = "",
    val groupKey: String = "",
    val joinCode: String = "",
    val verifiedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val hasActiveAccess: Boolean
        get() = status == "active" && groupKey.length >= 12

    val isCodeReady: Boolean
        get() = status == "code_ready" && joinCode.isNotBlank() && groupKey.length >= 12
}

@Keep
@IgnoreExtraProperties
data class PaymentRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userName: String = "",
    val userEmail: String = "",
    val phoneNumber: String = "",
    val channel: String = "control_number",
    val lipaOrControlTarget: String = "",
    val merchantName: String = PaymentConstants.MERCHANT_NAME,
    val transactionRef: String = "",
    val amountTzs: Long = PaymentConstants.CONTRIBUTION_TZS,
    val status: String = "pending",
    val reviewerNote: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DiscussionTopic(
    @DocumentId val id: String = "",
    val title: String = "",
    val description: String = "",
    val category: String = "Jamii",
    val creatorId: String = "",
    val creatorName: String = "",
    val visibility: String = "active",
    val messageCount: Long = 0L,
    val lastMessagePreview: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DiscussionMessage(
    @DocumentId val id: String = "",
    val topicId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val replyToSender: String = "",
    val replyToSnippet: String = "",
    val groupKey: String = "",
    val likeCount: Long = 0L,
    val mediaType: String = "none",
    val mediaId: String = "",
    val mediaMimeType: String = "",
    val mediaThumbnailBase64: String = "",
    val mediaDurationMs: Long = 0L,
    val mediaChunkCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class PreparedMedia(
    val mediaType: String,
    val mimeType: String,
    val bytes: ByteArray,
    val thumbnailBase64: String,
    val durationMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreparedMedia) return false
        return mediaType == other.mediaType &&
            mimeType == other.mimeType &&
            bytes.contentEquals(other.bytes) &&
            thumbnailBase64 == other.thumbnailBase64 &&
            durationMs == other.durationMs
    }

    override fun hashCode(): Int {
        var result = mediaType.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + thumbnailBase64.hashCode()
        result = 31 * result + durationMs.hashCode()
        return result
    }
}

@Keep
@IgnoreExtraProperties
data class AppSetting(
    @DocumentId val id: String = "",
    val groupKey: String = PaymentConstants.DEFAULT_GROUP_KEY,
    val feeTzs: Long = PaymentConstants.CONTRIBUTION_TZS,
    val merchantName: String = PaymentConstants.MERCHANT_NAME,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
