package com.afrajul.loopwidget.data

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.afrajul.loopwidget.widget.LoopWidgetReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

data class StorageStats(
    val activeWidgetCount: Int,
    val totalBytes: Long,
    val orphanDirectoryCount: Int
)

object ImageStorageManager {

    private const val WIDGETS_ROOT_DIR = "widgets"
    private const val SOURCE_FILENAME = "source.jpg"
    private const val RENDERED_FILENAME = "rendered.jpg"
    private const val TEMP_FILENAME = "temp.jpg"

    // Legacy Stage 4 single-widget files for automatic migration
    private const val LEGACY_SOURCE_FILENAME = "source_image.jpg"
    private const val LEGACY_WIDGET_FILENAME = "widget_custom_image.jpg"

    private const val PREFS_NAME = "loopwidget_crop_prefs"
    private const val MAX_SOURCE_DIMENSION_PX = 1600
    private const val MAX_WIDGET_DIMENSION_PX = 1080

    private val migrationMutex = Mutex()

    private fun getWidgetDir(context: Context, appWidgetId: Int): File {
        val dir = File(File(context.filesDir, WIDGETS_ROOT_DIR), "widget_$appWidgetId")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun getSourceFile(context: Context, appWidgetId: Int): File =
        File(getWidgetDir(context, appWidgetId), SOURCE_FILENAME)

    private fun getRenderedFile(context: Context, appWidgetId: Int): File =
        File(getWidgetDir(context, appWidgetId), RENDERED_FILENAME)

    private fun prefKey(appWidgetId: Int, field: String): String =
        "widget_${appWidgetId}_$field"

    suspend fun getActiveWidgetIds(context: Context): List<Int> = withContext(Dispatchers.IO) {
        getActiveWidgetIdsInternal(context)
    }

    private fun getActiveWidgetIdsInternal(context: Context): List<Int> {
        return try {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, LoopWidgetReceiver::class.java)
            manager.getAppWidgetIds(component)
                .filter { it != AppWidgetManager.INVALID_APPWIDGET_ID }
                .sorted()
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    suspend fun getStorageStats(context: Context): StorageStats = withContext(Dispatchers.IO) {
        try {
            val activeIds = getActiveWidgetIdsInternal(context).toSet()
            val root = File(context.filesDir, WIDGETS_ROOT_DIR)
            if (!root.exists()) {
                return@withContext StorageStats(
                    activeWidgetCount = activeIds.size,
                    totalBytes = 0L,
                    orphanDirectoryCount = 0
                )
            }

            var totalBytes = 0L
            var orphanCount = 0

            root.listFiles()?.forEach { child ->
                totalBytes += calculateDirectorySize(child)
                if (child.isDirectory && child.name.startsWith("widget_")) {
                    val id = child.name.removePrefix("widget_").toIntOrNull()
                    if (id == null || !activeIds.contains(id)) {
                        orphanCount++
                    }
                }
            }

            StorageStats(
                activeWidgetCount = activeIds.size,
                totalBytes = totalBytes,
                orphanDirectoryCount = orphanCount
            )
        } catch (e: Exception) {
            e.printStackTrace()
            StorageStats(activeWidgetCount = 0, totalBytes = 0L, orphanDirectoryCount = 0)
        }
    }

    suspend fun cleanupOrphanedWidgetDirs(context: Context): Int = withContext(Dispatchers.IO) {
        try {
            val activeIds = getActiveWidgetIdsInternal(context).toSet()
            val root = File(context.filesDir, WIDGETS_ROOT_DIR)
            if (!root.exists()) return@withContext 0

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            var removedCount = 0

            root.listFiles()?.forEach { child ->
                if (child.isDirectory && child.name.startsWith("widget_")) {
                    val id = child.name.removePrefix("widget_").toIntOrNull()
                    if (id == null || !activeIds.contains(id)) {
                        if (child.deleteRecursively()) {
                            removedCount++
                        }
                        if (id != null) {
                            editor.remove(prefKey(id, "scale_mode"))
                                .remove(prefKey(id, "aspect_preset"))
                                .remove(prefKey(id, "zoom"))
                                .remove(prefKey(id, "offset_x"))
                                .remove(prefKey(id, "offset_y"))
                        }
                    }
                }
            }
            editor.apply()
            removedCount
        } catch (e: Exception) {
            e.printStackTrace()
            0
        }
    }

    private fun calculateDirectorySize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { calculateDirectorySize(it) } ?: 0L
    }

    suspend fun migrateLegacyDataIfNeeded(context: Context) = withContext(Dispatchers.IO) {
        migrationMutex.withLock {
            migrateLegacyDataInternal(context)
        }
    }

    private fun migrateLegacyDataInternal(context: Context) {
        try {
            val legacySource = File(context.filesDir, LEGACY_SOURCE_FILENAME)
            val legacyRendered = File(context.filesDir, LEGACY_WIDGET_FILENAME)
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val hasLegacyPrefs = prefs.contains("scale_mode")

            if (!legacySource.exists() && !legacyRendered.exists() && !hasLegacyPrefs) {
                return
            }

            val activeIds = getActiveWidgetIdsInternal(context)
            val targetId = activeIds.firstOrNull() ?: return

            val targetSource = getSourceFile(context, targetId)
            val targetRendered = getRenderedFile(context, targetId)

            if (legacySource.exists() && legacySource.length() > 0L && !targetSource.exists()) {
                legacySource.copyTo(targetSource, overwrite = false)
            }
            if (legacyRendered.exists() && legacyRendered.length() > 0L && !targetRendered.exists()) {
                legacyRendered.copyTo(targetRendered, overwrite = false)
            }

            if (hasLegacyPrefs) {
                val editor = prefs.edit()
                prefs.getString("scale_mode", null)?.let {
                    if (!prefs.contains(prefKey(targetId, "scale_mode"))) {
                        editor.putString(prefKey(targetId, "scale_mode"), it)
                    }
                }
                prefs.getString("aspect_preset", null)?.let {
                    if (!prefs.contains(prefKey(targetId, "aspect_preset"))) {
                        editor.putString(prefKey(targetId, "aspect_preset"), it)
                    }
                }
                if (prefs.contains("zoom") && !prefs.contains(prefKey(targetId, "zoom"))) {
                    editor.putFloat(prefKey(targetId, "zoom"), prefs.getFloat("zoom", 1f))
                }
                if (prefs.contains("offset_x") && !prefs.contains(prefKey(targetId, "offset_x"))) {
                    editor.putFloat(prefKey(targetId, "offset_x"), prefs.getFloat("offset_x", 0f))
                }
                if (prefs.contains("offset_y") && !prefs.contains(prefKey(targetId, "offset_y"))) {
                    editor.putFloat(prefKey(targetId, "offset_y"), prefs.getFloat("offset_y", 0f))
                }
                editor.remove("scale_mode")
                    .remove("aspect_preset")
                    .remove("zoom")
                    .remove("offset_x")
                    .remove("offset_y")
                    .apply()
            }

            legacySource.delete()
            legacyRendered.delete()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun loadCropTransform(context: Context, appWidgetId: Int): CropTransform =
        withContext(Dispatchers.IO) {
            migrationMutex.withLock {
                migrateLegacyDataInternal(context)
            }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val modeName = prefs.getString(prefKey(appWidgetId, "scale_mode"), WidgetScaleMode.FILL.name)
            val presetName = prefs.getString(prefKey(appWidgetId, "aspect_preset"), FrameAspectPreset.SQUARE.name)

            val scaleMode = runCatching {
                WidgetScaleMode.valueOf(modeName ?: WidgetScaleMode.FILL.name)
            }.getOrDefault(WidgetScaleMode.FILL)

            val aspectPreset = runCatching {
                FrameAspectPreset.valueOf(presetName ?: FrameAspectPreset.SQUARE.name)
            }.getOrDefault(FrameAspectPreset.SQUARE)

            CropTransform(
                scaleMode = scaleMode,
                aspectPreset = aspectPreset,
                zoom = prefs.getFloat(prefKey(appWidgetId, "zoom"), 1f).coerceIn(1f, 4f),
                offsetXFraction = prefs.getFloat(prefKey(appWidgetId, "offset_x"), 0f).coerceIn(-1f, 1f),
                offsetYFraction = prefs.getFloat(prefKey(appWidgetId, "offset_y"), 0f).coerceIn(-1f, 1f)
            )
        }

    private fun saveCropTransform(context: Context, appWidgetId: Int, transform: CropTransform) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(prefKey(appWidgetId, "scale_mode"), transform.scaleMode.name)
            .putString(prefKey(appWidgetId, "aspect_preset"), transform.aspectPreset.name)
            .putFloat(prefKey(appWidgetId, "zoom"), transform.zoom)
            .putFloat(prefKey(appWidgetId, "offset_x"), transform.offsetXFraction)
            .putFloat(prefKey(appWidgetId, "offset_y"), transform.offsetYFraction)
            .apply()
    }

    suspend fun importAndRenderImage(
        context: Context,
        appWidgetId: Int,
        uri: Uri,
        initialTransform: CropTransform = CropTransform()
    ): Boolean = withContext(Dispatchers.IO) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@withContext false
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

            val sourceFile = getSourceFile(context, appWidgetId)
            FileOutputStream(sourceFile).use { out ->
                if (!boundedSource.compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                    boundedSource.recycle()
                    return@withContext false
                }
                out.flush()
            }

            val rendered = renderCroppedWidgetBitmap(context, appWidgetId, boundedSource, initialTransform)
            boundedSource.recycle()
            rendered
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    suspend fun applyCropTransform(
        context: Context,
        appWidgetId: Int,
        transform: CropTransform
    ): Boolean = withContext(Dispatchers.IO) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@withContext false
        val source = loadSourceBitmapInternal(context, appWidgetId) ?: return@withContext false
        val success = renderCroppedWidgetBitmap(context, appWidgetId, source, transform)
        source.recycle()
        success
    }

    private fun renderCroppedWidgetBitmap(
        context: Context,
        appWidgetId: Int,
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
            canvas.drawColor(Color.parseColor("#15171C"))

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

            val widgetDir = getWidgetDir(context, appWidgetId)
            val tempFile = File(widgetDir, TEMP_FILENAME)
            val targetFile = getRenderedFile(context, appWidgetId)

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
                saveCropTransform(context, appWidgetId, transform)
            }
            renamed
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    suspend fun loadSourceBitmap(context: Context, appWidgetId: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@withContext null
            migrationMutex.withLock {
                migrateLegacyDataInternal(context)
            }
            loadSourceBitmapInternal(context, appWidgetId)
        }

    private fun loadSourceBitmapInternal(context: Context, appWidgetId: Int): Bitmap? {
        return try {
            val file = getSourceFile(context, appWidgetId)
            if (!file.exists() || file.length() == 0L) return null
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun loadWidgetBitmap(context: Context, appWidgetId: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@withContext null
            migrationMutex.withLock {
                migrateLegacyDataInternal(context)
            }
            try {
                val file = getRenderedFile(context, appWidgetId)
                if (!file.exists() || file.length() == 0L) return@withContext null
                BitmapFactory.decodeFile(file.absolutePath)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

    suspend fun clearWidgetImage(context: Context, appWidgetId: Int): Boolean =
        withContext(Dispatchers.IO) {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@withContext false
            try {
                getSourceFile(context, appWidgetId).delete()
                getRenderedFile(context, appWidgetId).delete()
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(prefKey(appWidgetId, "scale_mode"))
                    .remove(prefKey(appWidgetId, "aspect_preset"))
                    .remove(prefKey(appWidgetId, "zoom"))
                    .remove(prefKey(appWidgetId, "offset_x"))
                    .remove(prefKey(appWidgetId, "offset_y"))
                    .apply()
                true
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
        }

    suspend fun deleteWidgetData(context: Context, appWidgetId: Int) =
        withContext(Dispatchers.IO) {
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return@withContext
            try {
                val dir = File(File(context.filesDir, WIDGETS_ROOT_DIR), "widget_$appWidgetId")
                if (dir.exists()) {
                    dir.deleteRecursively()
                }
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(prefKey(appWidgetId, "scale_mode"))
                    .remove(prefKey(appWidgetId, "aspect_preset"))
                    .remove(prefKey(appWidgetId, "zoom"))
                    .remove(prefKey(appWidgetId, "offset_x"))
                    .remove(prefKey(appWidgetId, "offset_y"))
                    .apply()
            } catch (e: Exception) {
                e.printStackTrace()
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
     
