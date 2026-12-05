package com.example.data

import android.content.Context
import android.util.Base64
import com.example.BuildConfig
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs

class DiscussionRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val paymentApi: PaymentGatewayService? = PaymentGatewayClient.createIfConfigured()
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Tafadhali ingia kwa Google kwanza.")
    }

    fun generateControlNumber(userId: String): String {
        val hashDigits = abs(userId.hashCode().toLong()) % 1_000_000L
        return "99500" + hashDigits.toString().padStart(6, '0')
    }

    fun observeMembership(userId: String): Flow<Membership?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mtumiaji amebadilika" }
        val path = "memberships/$uid"
        emitAll(
            db.collection("memberships").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(Membership::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureMembershipInitialized(
        userId: String,
        displayName: String,
        isAdmin: Boolean
    ): Result<Unit> {
        val docPath = "memberships/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Mtumiaji amebadilika" }
            val cleanName = displayName.trim().ifEmpty { "Mwanachama" }.take(60)
            val controlNo = generateControlNumber(uid)

            if (isAdmin) {
                val settingsRef = db.collection("app_settings").document("group_access")
                val settingsSnap = settingsRef.get().await()
                val groupKey = if (settingsSnap.exists()) {
                    settingsSnap.getString("groupKey")?.takeIf { it.length >= 12 }
                        ?: PaymentConstants.DEFAULT_GROUP_KEY
                } else {
                    val newKey = PaymentConstants.DEFAULT_GROUP_KEY
                    settingsRef.set(
                        mapOf(
                            "groupKey" to newKey,
                            "feeTzs" to PaymentConstants.CONTRIBUTION_TZS,
                            "airtelLipaNumber" to PaymentConstants.AIRTEL_LIPA_NUMBER,
                            "tigoLipaNumber" to PaymentConstants.TIGO_LIPA_NUMBER,
                            "merchantName" to PaymentConstants.MERCHANT_NAME,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    newKey
                }

                val memRef = db.collection("memberships").document(uid)
                val memSnap = memRef.get().await()
                if (!memSnap.exists()) {
                    memRef.set(
                        mapOf(
                            "userId" to uid,
                            "displayName" to cleanName,
                            "controlNumber" to controlNo,
                            "status" to "active",
                            "amountTzs" to PaymentConstants.CONTRIBUTION_TZS,
                            "paymentChannel" to "control_number",
                            "lastReference" to "ADMIN-ACCESS",
                            "groupKey" to groupKey,
                            "joinCode" to "LUDT-ADMIN-VIP",
                            "verifiedBy" to "admin",
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }

                // Seed starter discussion topics if none exist yet
                val existingTopics = db.collection("topics")
                    .whereEqualTo("visibility", "active")
                    .limit(1)
                    .get()
                    .await()
                if (existingTopics.isEmpty) {
                    seedStarterTopics(uid, cleanName)
                }
            } else {
                val memRef = db.collection("memberships").document(uid)
                val memSnap = memRef.get().await()
                if (!memSnap.exists()) {
                    memRef.set(
                        mapOf(
                            "userId" to uid,
                            "displayName" to cleanName,
                            "controlNumber" to controlNo,
                            "status" to "unpaid",
                            "amountTzs" to 0L,
                            "paymentChannel" to "",
                            "lastReference" to "",
                            "groupKey" to "",
                            "joinCode" to "",
                            "verifiedBy" to "",
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun regenerateControlNumber(userId: String, userName: String): Result<String> {
        val memPath = "memberships/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Mtumiaji amebadilika" }

            var generated = "99500" + ((100_000..999_999).random()).toString()
            if (paymentApi != null &&
                BuildConfig.PAYMENT_API_KEY.isNotBlank() &&
                BuildConfig.PAYMENT_API_KEY != "UNCONFIGURED"
            ) {
                try {
                    val res = paymentApi.createControlNumber(
                        authHeader = "Bearer ${BuildConfig.PAYMENT_API_KEY}",
                        body = CreateControlNumberRequestBody(
                            userId = uid,
                            userName = userName
                        )
                    )
                    if (res.controlNumber.length in 6..24) {
                        generated = res.controlNumber
                    }
                } catch (_: Exception) {
                    // Fallback to local invoice reference number
                }
            }

            db.collection("memberships").document(uid)
                .update(
                    mapOf(
                        "controlNumber" to generated,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(generated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, memPath)
            Result.failure(e)
        }
    }

    suspend fun checkControlNumberPaymentStatus(controlNumber: String): Result<String> {
        return try {
            requireUserId()
            if (paymentApi != null &&
                BuildConfig.PAYMENT_API_KEY.isNotBlank() &&
                BuildConfig.PAYMENT_API_KEY != "UNCONFIGURED"
            ) {
                val res = paymentApi.checkControlNumberStatus(
                    authHeader = "Bearer ${BuildConfig.PAYMENT_API_KEY}",
                    controlNumber = controlNumber
                )
                val msg = if (res.paid && res.joinCode.isNotBlank()) {
                    "Malipo yamethibitishwa! Join Code yako ni: ${res.joinCode}"
                } else {
                    res.message.ifBlank { "Control Number $controlNumber bado inasubiri malipo." }
                }
                Result.success(msg)
            } else {
                Result.success(
                    "Control Number $controlNumber (Let Us Discuss) ipo tayari. Lipia TZS 500 kisha tuma muamala wako; Join Code itatokea hapa mara tu ikithibitishwa."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun redeemJoinCode(userId: String, enteredCode: String): Result<Unit> {
        val memPath = "memberships/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Mtumiaji amebadilika" }
            val cleanCode = enteredCode.trim().uppercase()
            require(cleanCode.length >= 4) { "Ingiza Join Code sahihi." }

            val snap = db.collection("memberships").document(uid).get().await()
            val current = snap.toObject(Membership::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: throw IllegalStateException("Wasifu haujapatikana.")

            if (current.hasActiveAccess) {
                return Result.success(Unit)
            }
            require(current.status == "code_ready" && current.joinCode.isNotBlank()) {
                "Join Code bado haijatolewa. Lipia TZS 500 kwanza ili upate code yako."
            }
            require(cleanCode == current.joinCode.uppercase()) {
                "Join Code uliyoingiza si sahihi. Code yako ni ${current.joinCode}."
            }

            db.collection("memberships").document(uid)
                .update(
                    mapOf(
                        "status" to "active",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, memPath)
            Result.failure(e)
        }
    }

    private suspend fun seedStarterTopics(adminUid: String, adminName: String) {
        val starters = listOf(
            Triple(
                "Fursa za Biashara & Mitaji Midogo 2026",
                "Jadili mbinu za kuanzisha biashara kwa mtaji mdogo Tanzania na usimamizi wa fedha.",
                "Biashara"
            ),
            Triple(
                "Teknolojia, App & Ubunifu wa Kidijitali",
                "Mada kuhusu teknolojia mpya, biashara mtandaoni, na matumizi ya zana za kisasa.",
                "Teknolojia"
            ),
            Triple(
                "Kilimo cha Kisasa & Masoko ya Mazao",
                "Uzoefu wa kilimo biashara, umwagiliaji, na kutafuta wanunuzi wa uhakika.",
                "Kilimo"
            ),
            Triple(
                "Ajira, CV Bora & Maendeleo ya Kazi",
                "Tushirikishane nafasi za kazi, ujasiriamali wa huduma, na kukuza ujuzi.",
                "Elimu & Kazi"
            )
        )
        val batch = db.batch()
        starters.forEach { (title, desc, cat) ->
            val ref = db.collection("topics").document()
            batch.set(
                ref,
                mapOf(
                    "title" to title,
                    "description" to desc,
                    "category" to cat,
                    "creatorId" to adminUid,
                    "creatorName" to adminName,
                    "visibility" to "active",
                    "messageCount" to 0L,
                    "lastMessagePreview" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        batch.commit().await()
    }

    suspend fun submitPaymentRequest(
        userId: String,
        userName: String,
        userEmail: String,
        phoneNumber: String,
        channel: PaymentChannel,
        transactionRef: String,
        controlNumber: String
    ): Result<String> {
        val cleanPhone = phoneNumber.trim()
        val cleanRef = transactionRef.trim().uppercase()
        require(cleanPhone.length in 6..20) { "Weka namba sahihi ya simu (tarakimu 6–20)." }
        require(cleanRef.length in 4..64) { "Weka namba ya muamala (angalau herufi 4)." }

        val target = when (channel) {
            PaymentChannel.AIRTEL_LIPA -> PaymentConstants.AIRTEL_LIPA_NUMBER
            PaymentChannel.TIGO_LIPA -> PaymentConstants.TIGO_LIPA_NUMBER
            PaymentChannel.CONTROL_NUMBER -> controlNumber
        }
        val reqId = "pay_" + UUID.randomUUID().toString().replace("-", "").take(16)
        val reqPath = "payment_requests/$reqId"

        return try {
            val uid = requireUserId()
            check(uid == userId) { "Mtumiaji amebadilika" }

            // Optional external Payment Gateway API verification check if configured
            var apiNote = ""
            if (paymentApi != null &&
                BuildConfig.PAYMENT_API_KEY.isNotBlank() &&
                BuildConfig.PAYMENT_API_KEY != "UNCONFIGURED"
            ) {
                try {
                    val apiRes = paymentApi.verifyPayment(
                        authHeader = "Bearer ${BuildConfig.PAYMENT_API_KEY}",
                        body = VerifyPaymentRequestBody(
                            userId = uid,
                            phoneNumber = cleanPhone,
                            channel = channel.wireValue,
                            controlNumber = target,
                            merchantName = PaymentConstants.MERCHANT_NAME,
                            transactionRef = cleanRef,
                            amountTzs = PaymentConstants.CONTRIBUTION_TZS
                        )
                    )
                    apiNote = apiRes.message
                } catch (_: Exception) {
                    // Fallback gracefully to Firestore pending verification queue
                }
            }

            val cleanName = userName.trim().ifEmpty { "Mwanachama" }.take(60)
            val cleanEmail = userEmail.trim().take(120)

            val batch = db.batch()
            val reqRef = db.collection("payment_requests").document(reqId)
            batch.set(
                reqRef,
                mapOf(
                    "userId" to uid,
                    "userName" to cleanName,
                    "userEmail" to cleanEmail,
                    "phoneNumber" to cleanPhone,
                    "channel" to channel.wireValue,
                    "lipaOrControlTarget" to target,
                    "merchantName" to PaymentConstants.MERCHANT_NAME,
                    "transactionRef" to cleanRef,
                    "amountTzs" to PaymentConstants.CONTRIBUTION_TZS,
                    "status" to "pending",
                    "reviewerNote" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val memRef = db.collection("memberships").document(uid)
            batch.update(
                memRef,
                mapOf(
                    "displayName" to cleanName,
                    "status" to "pending",
                    "amountTzs" to PaymentConstants.CONTRIBUTION_TZS,
                    "paymentChannel" to channel.wireValue,
                    "lastReference" to cleanRef,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()

            val infoMsg = if (apiNote.isNotBlank()) apiNote
            else "Ombi la uthibitisho wa TZS 500 ($cleanRef) limetumwa. Utapewa access mara tu likithibitishwa."
            Result.success(infoMsg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, reqPath)
            Result.failure(e)
        }
    }

    fun observeUserPaymentRequests(userId: String): Flow<List<PaymentRequest>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mtumiaji amebadilika" }
        val path = "payment_requests"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(PaymentRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllPaymentRequestsForAdmin(): Flow<List<PaymentRequest>> = flow {
        val uid = requireUserId()
        val path = "payment_requests"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(PaymentRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun reviewPaymentRequest(
        request: PaymentRequest,
        approve: Boolean,
        note: String
    ): Result<Unit> {
        val reqPath = "payment_requests/${request.id}"
        return try {
            requireUserId()
            require(request.id.isNotBlank()) { "ID ya ombi haipo" }
            val generatedJoinCode = "LUDT-" + UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
            val cleanNote = note.trim().ifEmpty {
                if (approve) "Join Code: $generatedJoinCode • Malipo ya TZS 500 yamethibitishwa"
                else "Muamala haujathibitika. Tafadhali hakiki namba ya muamala."
            }.take(200)

            val settingsRef = db.collection("app_settings").document("group_access")
            val settingsSnap = settingsRef.get().await()
            val groupKey = settingsSnap.getString("groupKey")?.takeIf { it.length >= 12 }
                ?: PaymentConstants.DEFAULT_GROUP_KEY

            val batch = db.batch()
            val reqRef = db.collection("payment_requests").document(request.id)
            batch.update(
                reqRef,
                mapOf(
                    "status" to if (approve) "verified" else "rejected",
                    "reviewerNote" to cleanNote,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val memRef = db.collection("memberships").document(request.userId)
            if (approve) {
                batch.update(
                    memRef,
                    mapOf(
                        "status" to "code_ready",
                        "amountTzs" to PaymentConstants.CONTRIBUTION_TZS,
                        "groupKey" to groupKey,
                        "joinCode" to generatedJoinCode,
                        "verifiedBy" to "admin",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.update(
                    memRef,
                    mapOf(
                        "status" to "unpaid",
                        "amountTzs" to 0L,
                        "groupKey" to "",
                        "joinCode" to "",
                        "verifiedBy" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, reqPath)
            Result.failure(e)
        }
    }

    fun observeTopics(): Flow<List<DiscussionTopic>> = flow {
        val uid = requireUserId()
        val path = "topics"
        emitAll(
            db.collection(path)
                .whereEqualTo("visibility", "active")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(DiscussionTopic::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createTopic(
        userId: String,
        userName: String,
        title: String,
        description: String,
        category: String
    ): Result<Unit> {
        val cleanTitle = title.trim()
        val cleanDesc = description.trim()
        val cleanCat = category.trim().ifEmpty { "Jamii" }.take(40)
        require(cleanTitle.length in 3..100) { "Kichwa cha mada kiwe kati ya herufi 3 na 100." }
        require(cleanDesc.length in 5..400) { "Maelezo ya mada yawe kati ya herufi 5 na 400." }

        val docRef = db.collection("topics").document()
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Mtumiaji amebadilika" }
            val cleanName = userName.trim().ifEmpty { "Mwanachama" }.take(60)
            docRef.set(
                mapOf(
                    "title" to cleanTitle,
                    "description" to cleanDesc,
                    "category" to cleanCat,
                    "creatorId" to uid,
                    "creatorName" to cleanName,
                    "visibility" to "active",
                    "messageCount" to 0L,
                    "lastMessagePreview" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    fun observeMessages(topicId: String, groupKey: String, isAdmin: Boolean): Flow<List<DiscussionMessage>> = flow {
        val uid = requireUserId()
        val path = "topics/$topicId/messages"
        val collectionRef = db.collection("topics").document(topicId).collection("messages")
        val query = if (isAdmin) collectionRef else collectionRef.whereEqualTo("groupKey", groupKey)

        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(DiscussionMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun sendMessage(
        topicId: String,
        userId: String,
        senderName: String,
        text: String,
        replyToSender: String,
        replyToSnippet: String,
        groupKey: String,
        preparedMedia: PreparedMedia? = null
    ): Result<String> {
        val cleanText = text.trim()
        require(cleanText.length <= 1000) { "Ujumbe usizidi herufi 1000." }
        require(cleanText.isNotEmpty() || preparedMedia != null) { "Andika ujumbe au ambatanisha picha/video." }
        require(groupKey.length >= 12) { "Access key haipo. Hakikisha malipo ya TZS 500 yamethibitishwa." }

        val topicRef = db.collection("topics").document(topicId)
        val msgRef = topicRef.collection("messages").document()
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Mtumiaji amebadilika" }
            val cleanSender = senderName.trim().ifEmpty { "Mwanachama" }.take(60)
            val cleanReplySender = replyToSender.trim().take(60)
            val cleanReplySnippet = replyToSnippet.trim().take(120)

            var uploadedMediaId = ""
            var mediaType = "none"
            var mediaMime = ""
            var mediaThumb = ""
            var mediaDuration = 0L
            var mediaChunksCount = 0

            if (preparedMedia != null) {
                val chunks = MediaTransferHelper.chunkBytes(preparedMedia.bytes)
                require(chunks.size in 1..MediaTransferHelper.MAX_CHUNKS) {
                    "Faili ni kubwa sana kutumwa. Tafadhali chagua picha au video fupi zaidi."
                }
                uploadedMediaId = "med_" + UUID.randomUUID().toString().replace("-", "").take(16)
                mediaType = preparedMedia.mediaType
                mediaMime = preparedMedia.mimeType
                mediaThumb = preparedMedia.thumbnailBase64
                mediaDuration = preparedMedia.durationMs
                mediaChunksCount = chunks.size

                // Create parent media_blobs doc first so chunk security rules' exists() check passes
                db.collection("media_blobs").document(uploadedMediaId)
                    .set(
                        mapOf(
                            "uploaderId" to uid,
                            "topicId" to topicId,
                            "groupKey" to groupKey,
                            "mediaType" to mediaType,
                            "mimeType" to mediaMime,
                            "chunkCount" to mediaChunksCount,
                            "byteSize" to preparedMedia.bytes.size,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()

                chunks.chunked(8).forEachIndexed { batchIdx, group ->
                    val chunkBatch = db.batch()
                    group.forEachIndexed { localIdx, base64 ->
                        val index = batchIdx * 8 + localIdx
                        val chunkRef = db.collection("media_blobs").document(uploadedMediaId)
                            .collection("chunks").document("chunk_$index")
                        chunkBatch.set(
                            chunkRef,
                            mapOf(
                                "index" to index,
                                "uploaderId" to uid,
                                "groupKey" to groupKey,
                                "dataBase64" to base64,
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    chunkBatch.commit().await()
                }
            }

            val mediaLabel = when (mediaType) {
                "image" -> "[Picha]"
                "video" -> "[Video]"
                else -> ""
            }
            val bodySummary = listOf(mediaLabel, cleanText).filter { it.isNotBlank() }.joinToString(" ")
            val preview = "$cleanSender: ${bodySummary.take(90)}".take(140)

            val batch = db.batch()
            batch.set(
                msgRef,
                mapOf(
                    "topicId" to topicId,
                    "senderId" to uid,
                    "senderName" to cleanSender,
                    "text" to cleanText,
                    "replyToSender" to cleanReplySender,
                    "replyToSnippet" to cleanReplySnippet,
                    "groupKey" to groupKey,
                    "likeCount" to 0L,
                    "mediaType" to mediaType,
                    "mediaId" to uploadedMediaId,
                    "mediaMimeType" to mediaMime,
                    "mediaThumbnailBase64" to mediaThumb,
                    "mediaDurationMs" to mediaDuration,
                    "mediaChunkCount" to mediaChunksCount,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                topicRef,
                mapOf(
                    "messageCount" to FieldValue.increment(1L),
                    "lastMessagePreview" to preview,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(uploadedMediaId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun fetchMediaFile(
        context: Context,
        mediaId: String,
        mimeType: String,
        groupKey: String,
        isAdmin: Boolean
    ): Result<File> {
        val path = "media_blobs/$mediaId/chunks"
        return try {
            requireUserId()
            require(mediaId.isNotBlank()) { "Media haipatikani." }
            MediaTransferHelper.getExistingCachedFile(context, mediaId, mimeType)?.let { cached ->
                return Result.success(cached)
            }

            val chunksRef = db.collection("media_blobs").document(mediaId).collection("chunks")
            val query = if (isAdmin) chunksRef else chunksRef.whereEqualTo("groupKey", groupKey)
            val snapshot = query.get().await()
            if (snapshot.isEmpty) {
                throw IllegalStateException("Faili la picha au video halikupatikana.")
            }

            val orderedChunks = snapshot.documents
                .sortedBy { (it.getLong("index") ?: 0L).toInt() }
                .map { doc -> doc.getString("dataBase64").orEmpty() }
                .filter { it.isNotEmpty() }

            if (orderedChunks.isEmpty()) {
                throw IllegalStateException("Maudhui ya faili hayajakamilika.")
            }

            val targetFile = MediaTransferHelper.getCacheFile(context, mediaId, mimeType)
            withContext(Dispatchers.IO) {
                val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
                FileOutputStream(tempFile).use { fos ->
                    for (chunk in orderedChunks) {
                        fos.write(Base64.decode(chunk, Base64.DEFAULT))
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
            }
            Result.success(targetFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun likeMessage(topicId: String, messageId: String): Result<Unit> {
        val msgRef = db.collection("topics").document(topicId).collection("messages").document(messageId)
        return try {
            requireUserId()
            msgRef.update(
                mapOf(
                    "likeCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, msgRef.path)
            Result.failure(e)
        }
    }
}
