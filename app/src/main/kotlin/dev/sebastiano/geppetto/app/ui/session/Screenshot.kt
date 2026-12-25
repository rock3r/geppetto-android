// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import dev.sebastiano.geppetto.app.ui.scan.QrReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Saves the Mac's screen, as the phone last drew it, to Pictures/Geppetto at the stream's full
 * size. Like a Mac screenshot, the pointer is left out. Returns where it went, or `null` when there
 * was no picture to copy.
 */
suspend fun saveScreenshot(context: Context, view: SurfaceView, macName: String): String? {
    val bitmap = copyPicture(view) ?: return null
    return withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyy-MM-dd 'at' HH.mm.ss", Locale.ROOT).format(Date())
        val name = "${macName.replace(Regex("[/\\\\:*?\"<>|]"), "_")} $stamp.png"
        val folder = "${Environment.DIRECTORY_PICTURES}/Geppetto"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ?: error("no output stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            "$folder/$name"
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            null
        } finally {
            bitmap.recycle()
        }
    }
}

/** The Mac's picture as the phone last drew it, at the stream's full size. Nothing that lies over it is in the copy. */
internal suspend fun copyPicture(view: SurfaceView): Bitmap? {
    if (!view.holder.surface.isValid) return null
    // The buffer keeps the picture's own size (setFixedSize), not the view's.
    val frame = view.holder.surfaceFrame
    if (frame.width() <= 0 || frame.height() <= 0) return null
    val bitmap = Bitmap.createBitmap(frame.width(), frame.height(), Bitmap.Config.ARGB_8888)
    val copied = suspendCancellableCoroutine { continuation ->
        try {
            PixelCopy.request(view, bitmap, { result ->
                if (continuation.isActive) continuation.resume(result == PixelCopy.SUCCESS)
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            continuation.resume(false)
        }
    }
    return bitmap.takeIf { copied }
}

/** The text of a QR code in the Mac's picture now, if there is one. */
internal suspend fun readQrCode(view: SurfaceView): String? {
    val picture = copyPicture(view) ?: return null
    return withContext(Dispatchers.Default) {
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        val size = picture.width to picture.height
        picture.recycle()
        QrReader().read(pixels, size.first, size.second)
    }
}
