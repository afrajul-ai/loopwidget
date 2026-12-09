package com.afrajul.loopwidget.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ImageStorageManager {

    private const val WIDGET_IMAGE_FILENAME = "widget_custom_image.jpg"
    private const val TEMP_IMAGE_FILENAME = "widget_custom_image_tmp.jpg"
    private const val MAX_WIDGET_DIMENSION_PX = 1080

    private fun getSavedImageFile(context: Context): File {
        return File(context.filesDir, WIDGET_IMAGE_FILENAME)
    }

    fun hasCustomImage(context: Context): Boolean {
        val file = getSavedImageFile(context)
        return file.exists() && file.length() > 0L
    }

    suspend fun saveImageFromUri(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            // 1. Read image bounds without loading full pixels into memory
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }

            val rawWidth = boundsOptions.outWidth
            val rawHeight = boundsOptions.outHeight
            if (rawWidth <= 0 || rawHeight <= 0) {
                return@withContext false
            }

            // 2. Calculate power-of-two sample size to stay within widget memory limits
            var inSampleSize = 1
            while ((rawWidth / inSampleSize) > MAX_WIDGET_DIMENSION_PX * 2 ||
                (rawHeight / inSampleSize) > MAX_WIDGET_DIMENSION_PX * 2
            ) {
                inSampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
            }

            val decodedBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return@withContext false

            // 3. Apply EXIF orientation if needed
            val rotationDegrees = readExifRotation(context, uri)
            val orientedBitmap = if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(
                    decodedBitmap,
                    0,
                    0,
                    decodedBitmap.width,
                    decodedBitmap.height,
                    matrix,
                    true
                ).also {
                    if (it !== decodedBitmap) decodedBitmap.recycle()
                }
            } else {
                decodedBitmap
            }

            // 4. Scale down precisely to MAX_WIDGET_DIMENSION_PX on longest edge
            val finalBitmap = scaleBitmapDown(orientedBitmap, MAX_WIDGET_DIMENSION_PX)
            if (finalBitmap !== orientedBitmap) {
                orientedBitmap.recycle()
            }

            // 5. Write atomically via temp file so widget never reads a half-written image
            val tempFile = File(context.filesDir, TEMP_IMAGE_FILENAME)
            val targetFile = getSavedImageFile(context)

            FileOutputStream(tempFile).use { out ->
                val compressed = finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
                if (!compressed) {
                    finalBitmap.recycle()
                    tempFile.delete()
                    return@withContext false
                }
            }

            finalBitmap.recycle()

            if (targetFile.exists()) {
                targetFile.delete()
            }
            tempFile.renameTo(targetFile)
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun loadWidgetBitmap(context: Context): Bitmap? {
        return try {
            val file = getSavedImageFile(context)
            if (!file.exists() || file.length() == 0L) {
                return null
            }
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun clearCustomImage(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = getSavedImageFile(context)
            if (file.exists()) {
                file.delete()
            } else {
                true
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun readExifRotation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (
                    exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    private fun scaleBitmapDown(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxDimension && height <= maxDimension) {
            return bitmap
        }

        val ratio = width.toFloat() / height.toFloat()
        val newWidth: Int
        val newHeight: Int
        if (width >= height) {
            newWidth = maxDimension
            newHeight = (maxDimension / ratio).toInt().coerceAtLeast(1)
        } else {
            newHeight = maxDimension
            newWidth = (maxDimension * ratio).toInt().coerceAtLeast(1)
        }

        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }
}
