package com.afrajul.loopwidget.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

object ImageStorageManager {

    private const val SOURCE_IMAGE_FILENAME = "source_image.jpg"
    private const val WIDGET_IMAGE_FILENAME = "widget_custom_image.jpg"
    private const val TEMP_IMAGE_FILENAME = "widget_custom_image_tmp.jpg"
    private const val PREFS_NAME = "loopwidget_crop_prefs"
    private const val MAX_SOURCE_DIMENSION_PX = 1600
    private const val MAX_WIDGET_DIMENSION_PX = 1080

    private fun getSourceFile(context: Context): File =
        File(context.filesDir, SOURCE_IMAGE_FILENAME)

    private fun getWidgetFile(context: Context): File =
        File(context.filesDir, WIDGET_IMAGE_FILENAME)

    fun hasCustomImage(context: Context): Boolean {
        val widgetFile = getWidgetFile(context)
        return widgetFile.exists() && widgetFile.length() > 0L
    }

    fun loadCropTransform(context: Context): CropTransform {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val modeName = prefs.getString("scale_mode", WidgetScaleMode.FILL.name)
        val presetName = prefs.getString("aspect_preset", FrameAspectPreset.SQUARE.name)

        val scaleMode = runCatching {
            WidgetScaleMode.valueOf(modeName ?: WidgetScaleMode.FILL.name)
        }.getOrDefault(WidgetScaleMode.FILL)

        val aspectPreset = runCatching {
            FrameAspectPreset.valueOf(presetName ?: FrameAspectPreset.SQUARE.name)
        }.getOrDefault(FrameAspectPreset.SQUARE)

        return CropTransform(
            scaleMode = scaleMode,
            aspectPreset = aspectPreset,
            zoom = prefs.getFloat("zoom", 1f).coerceIn(1f, 4f),
            offsetXFraction = prefs.getFloat("offset_x", 0f).coerceIn(-1f, 1f),
            offsetYFraction = prefs.getFloat("offset_y", 0f).coerceIn(-1f, 1f)
        )
    }

    private fun saveCropTransform(context: Context, transform: CropTransform) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("scale_mode", transform.scaleMode.name)
            .putString("aspect_preset", transform.aspectPreset.name)
            .putFloat("zoom", transform.zoom)
            .putFloat("offset_x", transform.offsetXFraction)
            .putFloat("offset_y", transform.offsetYFraction)
            .apply()
    }

    /**
     * Imports a photo from the system Photo Picker into source_image.jpg,
     * resets crop transform to default Fill, and renders the widget bitmap.
     */
    suspend fun importAndRenderImage(
        context: Context,
        uri: Uri,
        initialTransform: CropTransform = CropTransform()
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }

            val rawWidth = boundsOptions.outWidth
            val rawHeight = boundsOptions.outHeight
            if (rawWidth <= 0 || rawHeight <= 0) return@withContext false

            var inSampleSize = 1
            while ((rawWidth / inSampleSize) > MAX_SOURCE_DIMENSION_PX * 2 ||
                (rawHeight / inSampleSize) > MAX_SOURCE_DIMENSION_PX * 2
            ) {
                inSampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return@withContext false

            val rotation = readExifRotation(context, uri)
            val oriented = if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(
                    decoded, 0, 0, decoded.width, decoded.height, matrix, true
                ).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val boundedSource = scaleBitmapDown(oriented, MAX_SOURCE_DIMENSION_PX)
            if (boundedSource !== oriented) oriented.recycle()

            val sourceFile = getSourceFile(context)
            FileOutputStream(sourceFile).use { out ->
                if (!boundedSource.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                    boundedSource.recycle()
                    return@withContext false
                }
                out.flush()
            }

            val rendered = renderCroppedWidgetBitmap(context, boundedSource, initialTransform)
            boundedSource.recycle()
            rendered
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Re-renders the widget bitmap from the stored source image using updated crop/zoom/pan settings.
     */
    suspend fun applyCropTransform(
        context: Context,
        transform: CropTransform
    ): Boolean = withContext(Dispatchers.IO) {
        val source = loadSourceBitmap(context) ?: return@withContext false
        val success = renderCroppedWidgetBitmap(context, source, transform)
        source.recycle()
        success
    }

    private fun renderCroppedWidgetBitmap(
        context: Context,
        source: Bitmap,
        transform: CropTransform
    ): Boolean {
        return try {
            val aspect = transform.aspectPreset.ratio
            val outWidth: Int
            val outHeight: Int
            if (aspect >= 1f) {
                outWidth = MAX_WIDGET_DIMENSION_PX
                outHeight = (MAX_WIDGET_DIMENSION_PX / aspect).toInt().coerceAtLeast(1)
            } else {
                outHeight = MAX_WIDGET_DIMENSION_PX
                outWidth = (MAX_WIDGET_DIMENSION_PX * aspect).toInt().coerceAtLeast(1)
            }

            val output = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            canvas.drawColor(Color.parseColor("#142834"))

            val srcW = source.width.toFloat()
            val srcH = source.height.toFloat()
            val dstW = outWidth.toFloat()
            val dstH = outHeight.toFloat()

            val baseScale = when (transform.scaleMode) {
                WidgetScaleMode.FILL -> max(dstW / srcW, dstH / srcH)
                WidgetScaleMode.FIT -> min(dstW / srcW, dstH / srcH)
            }

            val effectiveScale = baseScale * transform.zoom.coerceIn(1f, 4f)
            val drawnW = srcW * effectiveScale
            val drawnH = srcH * effectiveScale

            val maxPanX = max(0f, (drawnW - dstW) / 2f)
            val maxPanY = max(0f, (drawnH - dstH) / 2f)

            val centerX = (dstW / 2f) + (transform.offsetXFraction.coerceIn(-1f, 1f) * maxPanX)
            val centerY = (dstH / 2f) + (transform.offsetYFraction.coerceIn(-1f, 1f) * maxPanY)

            val matrix = Matrix().apply {
                postTranslate(-srcW / 2f, -srcH / 2f)
                postScale(effectiveScale, effectiveScale)
                postTranslate(centerX, centerY)
            }

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(source, matrix, paint)

            val tempFile = File(context.filesDir, TEMP_IMAGE_FILENAME)
            val targetFile = getWidgetFile(context)

            FileOutputStream(tempFile).use { out ->
                val ok = output.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.flush()
                if (!ok) {
                    output.recycle()
                    tempFile.delete()
                    return false
                }
            }
            output.recycle()

            if (targetFile.exists()) targetFile.delete()
            val renamed = tempFile.renameTo(targetFile)
            if (renamed) {
                saveCropTransform(context, transform)
            }
            renamed
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun loadSourceBitmap(context: Context): Bitmap? {
        return try {
            val file = getSourceFile(context)
            if (!file.exists() || file.length() == 0L) {
                // Backward compatibility if migrating from Stage 3
                val legacyWidget = getWidgetFile(context)
                if (legacyWidget.exists() && legacyWidget.length() > 0L) {
                    return BitmapFactory.decodeFile(legacyWidget.absolutePath)
                }
                return null
            }
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun loadWidgetBitmap(context: Context): Bitmap? {
        return try {
            val file = getWidgetFile(context)
            if (!file.exists() || file.length() == 0L) return null
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun clearCustomImage(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            getSourceFile(context).delete()
            getWidgetFile(context).delete()
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
            true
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
        if (width <= maxDimension && height <= maxDimension) return bitmap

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
