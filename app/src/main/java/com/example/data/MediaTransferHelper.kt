package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

object MediaTransferHelper {
    const val CHUNK_RAW_BYTES = 330_000
    const val MAX_CHUNKS = 32
    private const val MAX_IMAGE_RAW_BYTES = 350_000
    private const val MAX_VIDEO_DIRECT_BYTES = 4_200_000L
    private const val MAX_VIDEO_UPLOAD_BYTES = 8_500_000
    private const val MAX_VIDEO_DURATION_MS = 90_000L

    fun chunkBytes(bytes: ByteArray): List<String> {
        val out = mutableListOf<String>()
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + CHUNK_RAW_BYTES, bytes.size)
            val slice = bytes.copyOfRange(offset, end)
            out.add(Base64.encodeToString(slice, Base64.NO_WRAP))
            offset = end
        }
        return out
    }

    fun decodeBase64ToBitmap(base64: String): Bitmap? {
        if (base64.isBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    fun getCacheFile(context: Context, mediaId: String, mimeType: String): File {
        val dir = File(context.cacheDir, "ludt_media").apply { mkdirs() }
        val ext = if (mimeType.contains("video")) "mp4" else "jpg"
        return File(dir, "${mediaId}.$ext")
    }

    fun getExistingCachedFile(context: Context, mediaId: String, mimeType: String): File? {
        if (mediaId.isBlank()) return null
        val file = getCacheFile(context, mediaId, mimeType)
        return if (file.exists() && file.length() > 0L) file else null
    }

    suspend fun prepareImageFromUri(context: Context, uri: Uri): PreparedMedia =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val bitmap = decodeScaledBitmap(appContext, uri, maxDim = 1080)
                ?: throw IllegalStateException("Imeshindikana kusoma picha uliyochagua.")

            try {
                val mainBytes = compressBitmapUnderLimit(bitmap, MAX_IMAGE_RAW_BYTES)
                val thumbBitmap = scaleDown(bitmap, 320)
                val thumbBytes = try {
                    compressBitmapUnderLimit(thumbBitmap, 32_000)
                } finally {
                    if (thumbBitmap !== bitmap) thumbBitmap.recycle()
                }
                val thumbBase64 = Base64.encodeToString(thumbBytes, Base64.NO_WRAP)

                PreparedMedia(
                    mediaType = "image",
                    mimeType = "image/jpeg",
                    bytes = mainBytes,
                    thumbnailBase64 = thumbBase64,
                    durationMs = 0L
                )
            } finally {
                bitmap.recycle()
            }
        }

    suspend fun prepareVideoFromUri(context: Context, uri: Uri): PreparedMedia {
        val appContext = context.applicationContext
        val meta = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(appContext, uri)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val frame = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L)
                val thumbBase64 = if (frame != null) {
                    try {
                        val scaled = scaleDown(frame, 360)
                        try {
                            val bytes = compressBitmapUnderLimit(scaled, 38_000)
                            Base64.encodeToString(bytes, Base64.NO_WRAP)
                        } finally {
                            if (scaled !== frame) scaled.recycle()
                        }
                    } finally {
                        frame.recycle()
                    }
                } else {
                    ""
                }
                val sizeBytes = appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                    it.length
                } ?: -1L
                Triple(durationMs, thumbBase64, sizeBytes)
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }

        val (durationMs, thumbBase64, rawSize) = meta
        if (durationMs > MAX_VIDEO_DURATION_MS) {
            throw IllegalArgumentException("Video iwe fupi (isizidi sekunde 90) ili itumwe kwa haraka.")
        }

        val mime = appContext.contentResolver.getType(uri).orEmpty()
        val videoBytes = if (rawSize in 1L..MAX_VIDEO_DIRECT_BYTES && mime.contains("mp4", ignoreCase = true)) {
            withContext(Dispatchers.IO) {
                appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Imeshindikana kusoma video.")
            }
        } else {
            val compressedFile = File(appContext.cacheDir, "upload_${UUID.randomUUID()}.mp4")
            try {
                transcodeVideo480p(appContext, uri, compressedFile)
                withContext(Dispatchers.IO) {
                    compressedFile.readBytes()
                }
            } finally {
                compressedFile.delete()
            }
        }

        if (videoBytes.isEmpty()) {
            throw IllegalStateException("Video haina maudhui.")
        }
        if (videoBytes.size > MAX_VIDEO_UPLOAD_BYTES) {
            throw IllegalArgumentException("Video ni kubwa sana hata baada ya kubanwa. Tafadhali chagua video fupi (chini ya sekunde 45).")
        }

        return PreparedMedia(
            mediaType = "video",
            mimeType = "video/mp4",
            bytes = videoBytes,
            thumbnailBase64 = thumbBase64,
            durationMs = durationMs
        )
    }

    @OptIn(UnstableApi::class)
    private suspend fun transcodeVideo480p(
        context: Context,
        inputUri: Uri,
        outputFile: File
    ) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            if (outputFile.exists()) outputFile.delete()
            val mediaItem = MediaItem.fromUri(inputUri)
            val effects = Effects(
                emptyList(),
                listOf(Presentation.createForHeight(480))
            )
            val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                .setEffects(effects)
                .build()

            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(750_000)
                        .build()
                )
                .build()

            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (cont.isActive) {
                            cont.resumeWithException(
                                IllegalStateException("Imeshindikana kuandaa video: ${exportException.localizedMessage ?: "jaribu video fupi zaidi"}")
                            )
                        }
                    }
                })
                .build()

            cont.invokeOnCancellation {
                try {
                    transformer.cancel()
                } catch (_: Exception) {
                }
            }
            transformer.start(editedMediaItem, outputFile.absolutePath)
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val largest = max(w, h)
                if (largest > maxDim) {
                    val scale = maxDim.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        max(1, (w * scale).roundToInt()),
                        max(1, (h * scale).roundToInt())
                    )
                }
            }
            decoded
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sampleSize = 1
            val largest = max(bounds.outWidth, bounds.outHeight)
            while (largest / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            val scaled = scaleDown(raw, maxDim)
            if (scaled !== raw) raw.recycle()
            scaled
        }
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val largest = max(src.width, src.height)
        if (largest <= maxDim) return src
        val ratio = maxDim.toFloat() / largest.toFloat()
        val w = max(1, (src.width * ratio).roundToInt())
        val h = max(1, (src.height * ratio).roundToInt())
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun compressBitmapUnderLimit(bitmap: Bitmap, maxBytes: Int): ByteArray {
        val qualities = listOf(80, 68, 56, 44, 34)
        var best = ByteArray(0)
        for (q in qualities) {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, q, baos)
            best = baos.toByteArray()
            if (best.size <= maxBytes) return best
        }
        return best
    }
}
