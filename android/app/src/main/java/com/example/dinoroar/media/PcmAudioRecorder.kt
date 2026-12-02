package com.example.dinoroar.media

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.dinoroar.media.DiagnosticLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * 面向手机本地 sherpa-onnx 离线引擎的 16kHz 单声道 PCM 采集器。
 * 直接在内存中产出归一化 FloatArray [-1.0, 1.0] 采样，零临时文件与零转码开销。
 */
@Singleton
class PcmAudioRecorder @Inject constructor() {

    companion object {
        private const val TAG = "PcmAudioRecorder"
        const val SAMPLE_RATE = 16000
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var audioRecord: AudioRecord? = null
    private var recordJob: Job? = null
    private val recordingFlag = AtomicBoolean(false)

    // 预分配可扩展采样缓冲（16kHz 下 30 秒约 480,000 个 float，约 1.9MB）
    private val sampleLock = Any()
    private var floatBuffer = FloatArray(SAMPLE_RATE * 15)
    private var sampleCount = 0

    private val _amplitudeFlow = MutableStateFlow(0f)
    val amplitudeFlow: StateFlow<Float> = _amplitudeFlow.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        if (recordingFlag.get()) {
            DiagnosticLogger.log(TAG, "W", "PcmAudioRecorder 已在录音中，忽略重复启动")
            return false
        }

        val minBufBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufBytes <= 0) {
            DiagnosticLogger.log(TAG, "E", "设备不支持 16kHz 单声道 PCM 采集: minBuf=$minBufBytes")
            return false
        }

        val bufferSizeBytes = maxOf(minBufBytes * 2, 6400)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes
            )
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "E", "创建 AudioRecord 异常: ${e.message}", e)
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            DiagnosticLogger.log(TAG, "E", "AudioRecord 初始化状态异常: ${recorder.state}")
            try { recorder.release() } catch (_: Throwable) {}
            return false
        }

        synchronized(sampleLock) {
            sampleCount = 0
        }
        _amplitudeFlow.value = 0f

        return try {
            recorder.startRecording()
            audioRecord = recorder
            recordingFlag.set(true)

            recordJob = scope.launch {
                val readShorts = ShortArray(1600) // 每 100ms 一帧
                while (isActive && recordingFlag.get()) {
                    val readCount = try {
                        recorder.read(readShorts, 0, readShorts.size)
                    } catch (_: Throwable) {
                        -1
                    }
                    if (readCount > 0) {
                        appendSamples(readShorts, readCount)
                    }
                }
            }
            DiagnosticLogger.log(TAG, "I", "16kHz PCM 采集启动成功")
            true
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "E", "启动 AudioRecord 失败: ${e.message}", e)
            recordingFlag.set(false)
            try { recorder.release() } catch (_: Throwable) {}
            audioRecord = null
            false
        }
    }

    private fun appendSamples(shorts: ShortArray, count: Int) {
        var sumSq = 0.0
        synchronized(sampleLock) {
            val needed = sampleCount + count
            if (needed > floatBuffer.size) {
                val newCap = maxOf(floatBuffer.size * 2, needed + SAMPLE_RATE * 5)
                floatBuffer = floatBuffer.copyOf(newCap)
            }
            for (i in 0 until count) {
                val norm = shorts[i] / 32768.0f
                floatBuffer[sampleCount + i] = norm
                sumSq += (norm * norm).toDouble()
            }
            sampleCount += count
        }
        val rms = sqrt(sumSq / count).toFloat()
        // 映射至 0.0 ~ 1.0 视觉振幅范围供 HUD 音浪显示
        _amplitudeFlow.value = (rms * 6.5f).coerceIn(0f, 1f)
    }

    suspend fun stopAndGetSamples(): FloatArray {
        if (!recordingFlag.getAndSet(false)) {
            _amplitudeFlow.value = 0f
            return FloatArray(0)
        }

        val job = recordJob
        recordJob = null
        val rec = audioRecord
        audioRecord = null

        try {
            rec?.stop()
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "W", "AudioRecord stop 警告: ${e.message}")
        }
        try {
            job?.join()
        } catch (_: Throwable) {}
        try {
            rec?.release()
        } catch (_: Throwable) {}

        _amplitudeFlow.value = 0f

        return synchronized(sampleLock) {
            val result = floatBuffer.copyOfRange(0, sampleCount)
            sampleCount = 0
            result
        }
    }

    fun cancelRecording() {
        recordingFlag.set(false)
        recordJob?.cancel()
        recordJob = null
        val rec = audioRecord
        audioRecord = null
        try { rec?.stop() } catch (_: Throwable) {}
        try { rec?.release() } catch (_: Throwable) {}
        synchronized(sampleLock) {
            sampleCount = 0
        }
        _amplitudeFlow.value = 0f
    }

    fun isRecording(): Boolean = recordingFlag.get()
}

