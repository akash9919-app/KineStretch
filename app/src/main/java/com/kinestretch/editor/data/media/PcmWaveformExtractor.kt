package com.kinestretch.editor.data.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.kinestretch.editor.domain.model.WaveformData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.sqrt

object PcmWaveformExtractor {

    private const val TIMEOUT_US = 10_000L

    suspend fun extractWaveform(
        context: Context,
        uri: Uri,
        bucketDurationMs: Int = 10
    ): WaveformData? = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, uri, null)

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = format
                    break
                }
            }

            if (audioTrackIndex == -1 || inputFormat == null) return@withContext null

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext null
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }

            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val peaksList = ArrayList<Float>(
                ((durationUs / 1_000L) / bucketDurationMs).toInt().coerceAtLeast(256)
            )
            val rmsList = ArrayList<Float>(peaksList.capacity())

            var framesPerBucket = ((sampleRate.toLong() * bucketDurationMs) / 1_000L).toInt().coerceAtLeast(1)
            var currentBucketPeak = 0f
            var currentBucketSqSum = 0.0
            var currentBucketSampleCount = 0
            var currentBucketFrames = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuffer = codec.getInputBuffer(inIndex) ?: continue
                        val sampleSize = extractor.readSampleData(inBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIndex, 0, sampleSize, extractor.sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }

                when (val outIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        framesPerBucket = ((sampleRate.toLong() * bucketDurationMs) / 1_000L)
                            .toInt()
                            .coerceAtLeast(1)
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> if (outIndex >= 0) {
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null && bufferInfo.size > 0) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            outBuffer.order(ByteOrder.LITTLE_ENDIAN)

                            val isFloatPcm = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
                            val bytesPerSample = if (isFloatPcm) 4 else 2
                            val totalSamples = bufferInfo.size / bytesPerSample

                            var sampleIdx = 0
                            while (sampleIdx < totalSamples) {
                                var framePeak = 0f
                                var ch = 0
                                while (ch < channelCount && sampleIdx < totalSamples) {
                                    val normalized = if (isFloatPcm) {
                                        outBuffer.float.coerceIn(-1f, 1f)
                                    } else {
                                        outBuffer.short / 32768f
                                    }
                                    val absVal = abs(normalized)
                                    if (absVal > framePeak) framePeak = absVal
                                    currentBucketSqSum += (normalized * normalized).toDouble()
                                    currentBucketSampleCount++
                                    sampleIdx++
                                    ch++
                                }

                                if (framePeak > currentBucketPeak) {
                                    currentBucketPeak = framePeak
                                }
                                currentBucketFrames++

                                if (currentBucketFrames >= framesPerBucket) {
                                    val rms = if (currentBucketSampleCount > 0) {
                                        sqrt(currentBucketSqSum / currentBucketSampleCount).toFloat()
                                    } else {
                                        0f
                                    }
                                    peaksList.add(currentBucketPeak.coerceIn(0f, 1f))
                                    rmsList.add(rms.coerceIn(0f, 1f))

                                    currentBucketPeak = 0f
                                    currentBucketSqSum = 0.0
                                    currentBucketSampleCount = 0
                                    currentBucketFrames = 0
                                }
                            }
                        }

                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (currentBucketFrames > 0 && currentBucketSampleCount > 0) {
                val rms = sqrt(currentBucketSqSum / currentBucketSampleCount).toFloat()
                peaksList.add(currentBucketPeak.coerceIn(0f, 1f))
                rmsList.add(rms.coerceIn(0f, 1f))
            }

            val finalDurationMs = if (durationUs > 0L) {
                durationUs / 1_000L
            } else {
                peaksList.size.toLong() * bucketDurationMs
            }

            WaveformData(
                mediaUri = uri,
                bucketDurationMs = bucketDurationMs,
                peaks = peaksList.toFloatArray(),
                rms = rmsList.toFloatArray(),
                durationMs = finalDurationMs
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    suspend fun readDurationMs(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
