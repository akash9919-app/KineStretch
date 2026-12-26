package com.kinestretch.editor.data.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class FilmstripExtractor(
    private val context: Context,
    private val bucketStepMs: Long = 250L,
    private val thumbWidthPx: Int = 128,
    private val thumbHeightPx: Int = 96
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()

    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return value.width * value.height * 4
        }
    }

    private val _cacheVersion = MutableStateFlow(0)
    val cacheVersion: StateFlow<Int> = _cacheVersion.asStateFlow()

    fun getFrameOrRequest(uri: Uri, sourceTimeMs: Long): ImageBitmap? {
        val quantizedMs = (sourceTimeMs.coerceAtLeast(0L) / bucketStepMs) * bucketStepMs
        val key = "${uri}#$quantizedMs"

        cache.get(key)?.let { return it }

        if (inFlightKeys.add(key)) {
            scope.launch {
                try {
                    val bitmap = decodeScaledFrame(uri, quantizedMs * 1_000L)
                    if (bitmap != null) {
                        cache.put(key, bitmap.asImageBitmap())
                        _cacheVersion.update { it + 1 }
                    }
                } finally {
                    inFlightKeys.remove(key)
                }
            }
        }
        return null
    }

    private fun decodeScaledFrame(uri: Uri, timeUs: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    thumbWidthPx,
                    thumbHeightPx
                )
            } else {
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                raw?.let {
                    val scaled = Bitmap.createScaledBitmap(it, thumbWidthPx, thumbHeightPx, true)
                    if (scaled !== it) it.recycle()
                    scaled
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun clear() {
        cache.evictAll()
        inFlightKeys.clear()
        _cacheVersion.update { it + 1 }
    }

    fun release() {
        scope.cancel()
        cache.evictAll()
        inFlightKeys.clear()
    }
}
