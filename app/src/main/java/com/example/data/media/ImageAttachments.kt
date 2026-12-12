package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import com.example.crypto.AttachmentCrypto
import com.example.data.cloud.ChatRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Picks up a photo, shrinks it, strips its metadata, encrypts it and uploads the ciphertext.
 * Received photos are downloaded, decrypted and cached in app-private storage.
 */
class ImageAttachments(
    context: Context,
    private val chatRepository: ChatRepository
) {
    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.noBackupFilesDir, "qm_images").apply { mkdirs() }
    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loadLocks = HashMap<String, Mutex>()

    data class Prepared(val jpeg: ByteArray, val width: Int, val height: Int)

    /** Encrypts + uploads the photo; returns the message text (an encoded [AttachmentCrypto.ImageRef]). */
    suspend fun prepareAndUpload(uri: Uri, conversationId: String, caption: String): String {
        val prepared = withContext(Dispatchers.IO) { compress(uri) }
        val attachmentId = AttachmentCrypto.newAttachmentId()
        val sealed = withContext(Dispatchers.Default) {
            AttachmentCrypto.seal(prepared.jpeg, attachmentId, conversationId)
        }
        chatRepository.uploadAttachment(conversationId, attachmentId, sealed.blob)
        // Sender sees their own photo instantly without re-downloading it.
        withContext(Dispatchers.IO) { File(cacheDir, "$attachmentId.jpg").writeBytes(prepared.jpeg) }
        return AttachmentCrypto.encodeRef(
            AttachmentCrypto.ImageRef(
                attachmentId = attachmentId,
                keyHex = sealed.keyHex,
                width = prepared.width,
                height = prepared.height,
                sizeBytes = prepared.jpeg.size,
                caption = caption.trim()
            )
        )
    }

    /** Decrypted photo, downsampled to at most [maxDim] px. Null if unavailable or tampered with. */
    suspend fun load(conversationId: String, ref: AttachmentCrypto.ImageRef, maxDim: Int = 1080): Bitmap? {
        val memKey = "${ref.attachmentId}@$maxDim"
        memory.get(memKey)?.let { return it }
        val lock = synchronized(loadLocks) { loadLocks.getOrPut(ref.attachmentId) { Mutex() } }
        return lock.withLock {
            memory.get(memKey)?.let { return@withLock it }
            val file = File(cacheDir, "${ref.attachmentId}.jpg")
            if (!file.exists()) {
                val blob = runCatching { chatRepository.fetchAttachment(conversationId, ref.attachmentId) }
                    .getOrNull() ?: return@withLock null
                val plain = withContext(Dispatchers.Default) {
                    runCatching {
                        AttachmentCrypto.open(blob, ref.keyHex, ref.attachmentId, conversationId)
                    }.getOrNull()
                } ?: return@withLock null
                withContext(Dispatchers.IO) { file.writeBytes(plain) }
            }
            val bmp = withContext(Dispatchers.IO) { decodeFile(file, maxDim) } ?: return@withLock null
            memory.put(memKey, bmp)
            bmp
        }
    }

    fun clearCache() {
        memory.evictAll()
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    private fun compress(uri: Uri): Prepared {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Bounds-only decoding always returns null; success is judged by outWidth/outHeight below.
        val stream = resolver.openInputStream(uri) ?: error("Couldn't open that image.")
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "That file isn't a supported image." }

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_DIM) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("Couldn't read that image.")

        val orientation = runCatching {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        var bitmap = rotate(decoded, orientation)

        val scale = MAX_DIM.toFloat() / maxOf(bitmap.width, bitmap.height)
        if (scale < 1f) {
            bitmap = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        }

        // Re-encoding drops all EXIF metadata (GPS location, camera, timestamps).
        var quality = 85
        var out: ByteArray
        while (true) {
            out = ByteArrayOutputStream().use { bos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bos)
                bos.toByteArray()
            }
            if (out.size <= MAX_BYTES) break
            if (quality > 50) {
                quality -= 10
            } else {
                bitmap = Bitmap.createScaledBitmap(
                    bitmap, (bitmap.width * 0.8f).toInt(), (bitmap.height * 0.8f).toInt(), true
                )
            }
        }
        return Prepared(out, bitmap.width, bitmap.height)
    }

    private fun rotate(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.preScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.preScale(-1f, 1f) }
            else -> return src
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun decodeFile(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        const val MAX_DIM = 1600
        /** Keeps each encrypted photo comfortably under Firestore's 1 MiB document limit. */
        const val MAX_BYTES = 700 * 1024
    }
}
