package com.medchime.app.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val NAME = Regex("[0-9a-f-]{36}\\.jpg")

/** Pill photos, kept small and private to the app. Location and other details of the original are not copied. */
class Photos(val folder: File) {
    fun file(name: String): File {
        require(isValidName(name)) { "Not a photo name" }
        return File(folder, name)
    }

    suspend fun add(resolver: ContentResolver, source: Uri): String = withContext(Dispatchers.IO) {
        fun open() = resolver.openInputStream(source) ?: throw IOException("The photo could not be opened")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        if (largest <= 0) throw IOException("This file is not a photo")
        val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((largest / MAX_SIDE).coerceAtLeast(1)) }
        val raw = open().use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("This file is not a photo")
        val bitmap = upright(raw, open().use(::rotation))
        val name = "${UUID.randomUUID()}.jpg"
        folder.mkdirs()
        file(name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        name
    }

    fun delete(names: List<String>) = names.filter(::isValidName).forEach { file(it).delete() }

    private fun rotation(input: java.io.InputStream): Float =
        when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }

    private fun upright(raw: Bitmap, degrees: Float): Bitmap {
        val scale = (MAX_SIDE.toFloat() / maxOf(raw.width, raw.height)).coerceAtMost(1f)
        val matrix = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    }

    companion object {
        private const val MAX_SIDE = 900
        fun isValidName(name: String) = NAME.matches(name)

        /** A small file can unpack to a picture that fills the memory. Our own are at most [MAX_SIDE]. */
        fun isSmallEnough(bytes: ByteArray): Boolean {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            return maxOf(bounds.outWidth, bounds.outHeight) <= MAX_SIDE * 2
        }
    }
}
