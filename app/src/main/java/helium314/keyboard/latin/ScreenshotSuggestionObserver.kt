// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.concurrent.Executors

class ScreenshotSuggestionObserver(
    context: Context,
    private val listener: Listener,
) : AutoCloseable {
    fun interface Listener {
        fun onScreenshotAvailable(uri: Uri, thumbnail: Bitmap)
    }

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val mainHandler = Handler(Looper.getMainLooper())
    private val queryExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "recent-screenshot-query").apply { isDaemon = true }
    }
    private var active = false
    private var requestId = 0L
    private var lastDeliveredUri: Uri? = null

    private val observer = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) {
            refresh()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            refresh()
        }
    }

    @Synchronized
    fun start() {
        if (!hasReadPermission(appContext)) {
            stop()
            return
        }
        if (!active) {
            try {
                resolver.registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true,
                    observer,
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "Cannot observe media without image access", e)
                return
            }
            active = true
            lastDeliveredUri = null
        }
        refresh()
    }

    @Synchronized
    fun stop() {
        if (active) {
            resolver.unregisterContentObserver(observer)
            active = false
        }
        requestId++
        lastDeliveredUri = null
    }

    private fun refresh() {
        synchronized(this) {
            if (!active) return
            val currentRequest = ++requestId
            queryExecutor.execute {
                val screenshot = findRecentScreenshot()
                if (screenshot == null) return@execute
                synchronized(this) {
                    if (!active || currentRequest != requestId || screenshot.uri == lastDeliveredUri) return@execute
                    lastDeliveredUri = screenshot.uri
                    mainHandler.post {
                        synchronized(this) {
                            if (active && lastDeliveredUri == screenshot.uri) {
                                listener.onScreenshotAvailable(screenshot.uri, screenshot.thumbnail)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun findRecentScreenshot(): Screenshot? {
        val nowSeconds = System.currentTimeMillis() / 1000
        val cutoff = nowSeconds - SCREENSHOT_MAX_AGE_SECONDS
        val columns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.RELATIVE_PATH,
            )
        } else {
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED)
        }
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.DATE_ADDED} <= ? " +
                "AND (${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? OR ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?)"
        } else {
            "${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.DATE_ADDED} <= ? " +
                "AND ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        }
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(cutoff.toString(), nowSeconds.toString(), "%screenshot%", "%screenshots%")
        } else {
            arrayOf(cutoff.toString(), nowSeconds.toString(), "%screenshot%")
        }

        val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val imageUri = try {
            resolver.query(
                uri,
                columns,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                ContentUris.withAppendedId(
                    uri,
                    cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)),
                )
            } ?: return null
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot query recent screenshots without image access", e)
            return null
        }

        return try {
            val thumbnail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.loadThumbnail(imageUri, thumbnailSize(), null)
            } else {
                loadSampledThumbnail(imageUri)
            } ?: return null
            Screenshot(imageUri, thumbnail)
        } catch (e: IOException) {
            Log.w(TAG, "Unable to load recent screenshot thumbnail", e)
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot load recent screenshot without image access", e)
            null
        }
    }

    private fun thumbnailSize(): Size {
        val size = (THUMBNAIL_SIZE_DP * appContext.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        return Size(size, size)
    }

    private fun loadSampledThumbnail(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        val targetSize = (THUMBNAIL_SIZE_DP * appContext.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val sampleSize = minOf(bounds.outWidth / targetSize, bounds.outHeight / targetSize).coerceAtLeast(1)
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    override fun close() {
        stop()
        queryExecutor.shutdownNow()
    }

    private data class Screenshot(val uri: Uri, val thumbnail: Bitmap)

    companion object {
        private const val TAG = "ScreenshotSuggestion"
        private const val SCREENSHOT_MAX_AGE_SECONDS = 60L
        private const val THUMBNAIL_SIZE_DP = 48

        @JvmStatic
        fun hasReadPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
            val requiredPermission = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                    Manifest.permission.READ_MEDIA_IMAGES to Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                    Manifest.permission.READ_MEDIA_IMAGES to null
                else -> Manifest.permission.READ_EXTERNAL_STORAGE to null
            }
            val optionalPermission = requiredPermission.second
            return ContextCompat.checkSelfPermission(context, requiredPermission.first) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED ||
                (optionalPermission != null && ContextCompat.checkSelfPermission(
                    context,
                    optionalPermission,
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        }

        @JvmStatic
        fun readPermissions(): Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}
