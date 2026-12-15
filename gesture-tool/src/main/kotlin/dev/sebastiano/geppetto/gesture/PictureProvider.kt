// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.gesture

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

/** Serves the test picture as a PNG. */
class PictureProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri) = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(if (uri == BIG_URI) bigPicture() else picture(), ParcelFileDescriptor.MODE_READ_ONLY)

    /** 2400 × 2400 pixels of noise, which PNG can't compress: about 17 MB, over the Mac's limit. */
    private fun bigPicture(): File {
        val file = File(context!!.cacheDir, "big.png")
        if (!file.exists()) {
            val random = java.util.Random(1)
            val pixels = IntArray(2400 * 2400) { random.nextInt() or (0xff shl 24) }
            val bitmap = Bitmap.createBitmap(pixels, 2400, 2400, Bitmap.Config.ARGB_8888)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return file
    }

    private fun picture(): File {
        val file = File(context!!.cacheDir, "picture.png")
        if (!file.exists()) {
            val bitmap = Bitmap.createBitmap(320, 200, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                drawColor(Color.rgb(255, 140, 0))
                drawRect(0f, 0f, 80f, 80f, Paint().apply { color = Color.BLUE })
            }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return file
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val file = if (uri == BIG_URI) bigPicture() else picture()
        return MatrixCursor(columns).apply {
            addRow(columns.map { column ->
                when (column) {
                    OpenableColumns.DISPLAY_NAME -> NAME
                    OpenableColumns.SIZE -> file.length()
                    else -> null
                }
            })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val NAME = "Geppetto test picture.png"

        val URI: Uri = Uri.parse("content://dev.sebastiano.geppetto.gesture.picture/picture.png")
        val BIG_URI: Uri = Uri.parse("content://dev.sebastiano.geppetto.gesture.picture/big.png")
    }
}
