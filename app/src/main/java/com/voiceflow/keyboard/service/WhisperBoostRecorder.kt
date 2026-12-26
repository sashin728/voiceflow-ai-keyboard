package com.voiceflow.keyboard.service

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Streams 16 kHz mono 16-bit PCM via AudioRecord with hardware AutomaticGainControl and
 * NoiseSuppressor (when available), applies real-time software Whisper Boost gain/limiting,
 * and encodes directly into a lightweight M4A/AAC file suitable for 60+ minute recordings.
 */
class WhisperBoostRecorder(
    private val outputFile: File,
    private val onAmplitude: (Float) -> Unit
) {
    private val isRecording = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private val startError = AtomicReference<Throwable?>(null)
    private val gainProcessor = SoftSpeechGainProcessor()

    @Volatile
    private var workerThread: Thread? = null

    @Volatile
    private var recordedDurationUs: Long = 0L

    fun pause() {
        isPaused.set(true)
        onAmplitude(0f)
    }

    fun resume() {
        isPaused.set(false)
    }

    @SuppressLint("MissingPermission")
    fun start() {
        check(!isRecording.get()) { "WhisperBoostRecorder already running" }
        stopRequested.set(false)
        isPaused.set(false)
        startError.set(null)
        gainProcessor.reset()

        val readyLatch = java.util.concurrent.CountDownLatch(1)
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            runRecordingLoop(readyLatch)
        }, "VaaniFlow-WhisperRecorder")
        workerThread = thread
        thread.start()

        readyLatch.await()
        startError.get()?.let { throw it }
    }

    fun stop(): Boolean {
        isPaused.set(false)
        stopRequested.set(true)
        val thread = workerThread
        workerThread = null
        if (thread != null) {
            try {
                thread.join(8_000L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        return outputFile.exists() && outputFile.length() > 0L && recordedDurationUs > 0L
    }

    fun abort() {
        isPaused.set(false)
        stopRequested.set(true)
        val thread = workerThread
        workerThread = null
        if (thread != null) {
            try {
                thread.join(5_000L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun runRecordingLoop(readyLatch: java.util.concurrent.CountDownLatch) {
        var audioRecord: AudioRecord? = null
        var agc: AutomaticGainControl? = null
        var noiseSuppressor: NoiseSuppressor? = null
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var releasedLatch = false

        try {
            val minBufBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBufBytes <= 0) {
                throw IllegalStateException("AudioRecord buffer size unavailable ($minBufBytes)")
            }
            val readBufferBytes = maxOf(minBufBytes * 2, FRAME_SAMPLES * 2 * 4)

            audioRecord = createAudioRecordWithFallback(readBufferBytes)
            val sessionId = audioRecord.audioSessionId

            if (AutomaticGainControl.isAvailable()) {
                try {
                    agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
                } catch (_: Exception) {
                    agc = null
                }
            }
            if (NoiseSuppressor.isAvailable()) {
                try {
                    noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                } catch (_: Exception) {
                    noiseSuppressor = null
                }
            }

            val aacFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                SAMPLE_RATE_HZ,
                CHANNEL_COUNT
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE_BPS)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME_SAMPLES * 2 * 2)
            }

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Microphone could not start recording.")
            }

            isRecording.set(true)
            readyLatch.countDown()
            releasedLatch = true

            val pcmShorts = ShortArray(FRAME_SAMPLES)
            val pcmBytes = ByteArray(FRAME_SAMPLES * 2)
            val bufferInfo = MediaCodec.BufferInfo()
            var totalSamplesWritten = 0L

            while (!stopRequested.get()) {
                val readCount = audioRecord.read(pcmShorts, 0, pcmShorts.size)
                if (isPaused.get()) {
                    onAmplitude(0f)
                    continue
                }
                if (readCount > 0) {
                    val peak = gainProcessor.processInPlace(pcmShorts, readCount)
                    onAmplitude(peak)

                    val byteBuf = ByteBuffer.wrap(pcmBytes, 0, readCount * 2)
                        .order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until readCount) {
                        byteBuf.putShort(pcmShorts[i])
                    }

                    val ptsUs = (totalSamplesWritten * 1_000_000L) / SAMPLE_RATE_HZ
                    totalSamplesWritten += readCount
                    recordedDurationUs = (totalSamplesWritten * 1_000_000L) / SAMPLE_RATE_HZ

                    queuePcmInput(codec, pcmBytes, readCount * 2, ptsUs, false)
                    val state = drainEncoder(codec, muxer, bufferInfo, endOfStream = false, trackIndex, muxerStarted)
                    trackIndex = state.first
                    muxerStarted = state.second
                } else if (readCount < 0) {
                    break
                }
            }

            val finalPtsUs = (totalSamplesWritten * 1_000_000L) / SAMPLE_RATE_HZ
            queuePcmInput(codec, pcmBytes, 0, finalPtsUs, true)
            val finalState = drainEncoder(codec, muxer, bufferInfo, endOfStream = true, trackIndex, muxerStarted)
            trackIndex = finalState.first
            muxerStarted = finalState.second
        } catch (t: Throwable) {
            if (!releasedLatch) {
                startError.set(t)
                readyLatch.countDown()
                releasedLatch = true
            }
        } finally {
            isRecording.set(false)
            if (!releasedLatch) {
                readyLatch.countDown()
            }
            try {
                noiseSuppressor?.release()
            } catch (_: Exception) {
            }
            try {
                agc?.release()
            } catch (_: Exception) {
            }
            try {
                if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop()
                }
            } catch (_: Exception) {
            }
            try {
                audioRecord?.release()
            } catch (_: Exception) {
            }
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) {
                    muxer?.stop()
                }
            } catch (_: Exception) {
            }
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecordWithFallback(bufferSizeBytes: Int): AudioRecord {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        var lastError: Throwable? = null
        for (source in sources) {
            try {
                val record = AudioRecord(
                    source,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes
                )
                if (record.state == AudioRecord.STATE_INITIALIZED) {
                    return record
                }
                record.release()
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException("Failed to initialize AudioRecord", lastError)
    }

    private fun queuePcmInput(
        codec: MediaCodec,
        data: ByteArray,
        length: Int,
        presentationTimeUs: Long,
        endOfStream: Boolean
    ) {
        var offset = 0
        while (offset < length || endOfStream) {
            val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inputIndex >= 0) {
                val inputBuffer = codec.getInputBuffer(inputIndex) ?: return
                inputBuffer.clear()
                if (endOfStream && offset >= length) {
                    codec.queueInputBuffer(
                        inputIndex,
                        0,
                        0,
                        presentationTimeUs,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                    return
                }
                val chunk = minOf(length - offset, inputBuffer.remaining())
                inputBuffer.put(data, offset, chunk)
                val chunkPtsUs = presentationTimeUs + ((offset / 2L) * 1_000_000L) / SAMPLE_RATE_HZ
                codec.queueInputBuffer(inputIndex, 0, chunk, chunkPtsUs, 0)
                offset += chunk
                if (!endOfStream && offset >= length) return
            } else if (endOfStream) {
                continue
            } else {
                return
            }
        }
    }

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        currentTrackIndex: Int,
        currentMuxerStarted: Boolean
    ): Pair<Int, Boolean> {
        var trackIndex = currentTrackIndex
        var muxerStarted = currentMuxerStarted
        var eosAttempts = 0

        while (true) {
            val outputIndex = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) TIMEOUT_US else 0L)
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return trackIndex to muxerStarted
                    eosAttempts++
                    if (eosAttempts > 60) return trackIndex to muxerStarted
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outputIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outputIndex)
                    if (encodedData != null) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        return trackIndex to muxerStarted
                    }
                }
            }
        }
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
        private const val CHANNEL_COUNT = 1
        private const val BIT_RATE_BPS = 32_000
        private const val FRAME_SAMPLES = 320 // 20 ms at 16 kHz
        private const val TIMEOUT_US = 10_000L
    }
}
