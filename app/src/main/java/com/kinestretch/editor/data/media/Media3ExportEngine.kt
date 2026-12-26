package com.kinestretch.editor.data.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import com.kinestretch.editor.domain.model.ExportState
import com.kinestretch.editor.domain.model.TimelineProject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import androidx.media3.effect.TextOverlay as Media3TextOverlay

@OptIn(UnstableApi::class)
class Media3ExportEngine(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private var activeTransformer: Transformer? = null
    private var progressJob: Job? = null

    fun exportTimeline(project: TimelineProject, onState: (ExportState) -> Unit) {
        if (project.videoClips.isEmpty()) {
            onState(ExportState.Error("Add at least one video clip before exporting."))
            return
        }

        cancel()
        onState(ExportState.Exporting(0f))

        val stagingFile = File(context.cacheDir, "render_${System.currentTimeMillis()}.mp4")
        val composition = createComposition(project)

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    progressJob?.cancel()
                    scope.launch {
                        val galleryUri = insertIntoGallery(stagingFile, project.name)
                        stagingFile.delete()
                        if (galleryUri != null) onState(ExportState.Success(galleryUri))
                        else onState(ExportState.Error("Failed to save MP4 to Gallery."))
                    }
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    progressJob?.cancel()
                    stagingFile.delete()
                    onState(ExportState.Error(exportException.localizedMessage ?: "Export error."))
                }
            })
            .build()

        activeTransformer = transformer
        transformer.start(composition, stagingFile.absolutePath)

        val holder = ProgressHolder()
        progressJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onState(ExportState.Exporting((holder.progress / 100f).coerceIn(0f, 1f)))
                }
                delay(150L)
            }
        }
    }

    private fun createComposition(project: TimelineProject): Composition {
        val sequences = mutableListOf<EditedMediaItemSequence>()

        val videoSeq = EditedMediaItemSequence.Builder()
        val aspectFraming = Presentation.createForWidthAndHeight(
            project.aspectRatio.exportWidth,
            project.aspectRatio.exportHeight,
            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        )

        var cursorMs = 0L
        project.videoClips.sortedBy { it.timelineStartMs }.forEach { clip ->
            if (clip.timelineStartMs > cursorMs) {
                videoSeq.addGap((clip.timelineStartMs - cursorMs) * 1_000L)
            }

            val mediaItem = MediaItem.Builder()
                .setUri(clip.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.sourceStartMs)
                        .setEndPositionMs(clip.sourceEndMs)
                        .build()
                )
                .build()

            val audioEffects = mutableListOf<AudioProcessor>()
            val videoEffects = mutableListOf<Effect>(aspectFraming)

            if (abs(clip.speed - 1.0f) > 0.005f) {
                val constantSpeed = object : SpeedProvider {
                    override fun getSpeed(timeUs: Long): Float = clip.speed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                }
                val pair = Effects.createExperimentalSpeedChangingEffect(constantSpeed)
                audioEffects.add(pair.first)
                videoEffects.add(pair.second)
            }

            if (!clip.isMuted && abs(clip.volume - 1.0f) > 0.01f) {
                audioEffects.add(PcmGainProcessor(clip.volume))
            }

            val activeTexts = project.textOverlays.filter {
                it.timelineStartMs < clip.timelineEndMs && it.timelineEndMs > clip.timelineStartMs
            }
            if (activeTexts.isNotEmpty()) {
                val overlayList = activeTexts.map { text ->
                    val span = SpannableString(text.text).apply {
                        setSpan(ForegroundColorSpan(text.textColorArgb.toInt()), 0, length, 0)
                    }
                    val anchor = StaticOverlaySettings.Builder()
                        .setBackgroundFrameAnchor(
                            (text.normalizedX * 2f) - 1f,
                            1f - (text.normalizedY * 2f)
                        )
                        .build()
                    Media3TextOverlay.createStaticTextOverlay(span, anchor)
                }
                videoEffects.add(OverlayEffect(ImmutableList.copyOf(overlayList)))
            }

            videoSeq.addItem(
                EditedMediaItem.Builder(mediaItem)
                    .setRemoveAudio(clip.isMuted)
                    .setEffects(Effects(audioEffects, videoEffects))
                    .build()
            )
            cursorMs = clip.timelineEndMs
        }
        sequences.add(videoSeq.build())

        project.audioClips.filterNot { it.isMuted }.forEach { audioClip ->
            val audioSeq = EditedMediaItemSequence.Builder()
            if (audioClip.timelineStartMs > 0L) {
                audioSeq.addGap(audioClip.timelineStartMs * 1_000L)
            }

            val mediaItem = MediaItem.Builder()
                .setUri(audioClip.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(audioClip.sourceStartMs)
                        .setEndPositionMs(audioClip.sourceEndMs)
                        .build()
                )
                .build()

            val processors = mutableListOf<AudioProcessor>()
            if (abs(audioClip.speed - 1.0f) > 0.005f) {
                val constantSpeed = object : SpeedProvider {
                    override fun getSpeed(timeUs: Long): Float = audioClip.speed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                }
                processors.add(Effects.createExperimentalSpeedChangingEffect(constantSpeed).first)
            }
            if (abs(audioClip.volume - 1.0f) > 0.01f) {
                processors.add(PcmGainProcessor(audioClip.volume))
            }

            audioSeq.addItem(
                EditedMediaItem.Builder(mediaItem)
                    .setRemoveVideo(true)
                    .setEffects(Effects(processors, emptyList()))
                    .build()
            )
            sequences.add(audioSeq.build())
        }

        return Composition.Builder(sequences).build()
    }

    private suspend fun insertIntoGallery(source: File, title: String): Uri? =
        withContext(Dispatchers.IO) {
            val sanitized = title.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val fileName = "${sanitized}_${System.currentTimeMillis()}.mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/KineStretch")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val outputUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null

            try {
                resolver.openOutputStream(outputUri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(outputUri, values, null, null)
                }
                outputUri
            } catch (_: Throwable) {
                resolver.delete(outputUri, null, null)
                null
            }
        }

    fun cancel() {
        progressJob?.cancel()
        progressJob = null
        activeTransformer?.cancel()
        activeTransformer = null
    }
}

@OptIn(UnstableApi::class)
private class PcmGainProcessor(private val gain: Float) : BaseAudioProcessor() {
    override fun onConfigure(inputFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputFormat)
        }
        return inputFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val len = inputBuffer.remaining()
        if (len == 0) return
        val dest = replaceOutputBuffer(len)
        while (inputBuffer.hasRemaining()) {
            val v = (inputBuffer.short * gain)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            dest.putShort(v.toShort())
        }
        dest.flip()
    }
}
