package com.example.dinoroar.stt

import com.example.dinoroar.media.AudioPcmDecoder
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.media.PcmAudioRecorder
import com.example.dinoroar.network.DinoApiService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class SttStartOutcome {
    STARTED,
    FEATURE_DISABLED,
    NO_AVAILABLE_ENGINE,
    DEVICE_START_FAILED
}

data class SttTranscribeResult(
    val text: String,
    val fallbackNotice: String? = null
)

/**
 * 写日记页面语音输入的统一协调调度器：
 * 对外屏蔽「秘密基地服务器云端转写」、「手机本地 sherpa-onnx 离线推理」与「Android 系统自带语音沙箱」三种底层差异。
 * 当服务端 STT 在运行中突发宕机时，若本地存在离线模型，当场解码刚录制的音频并无缝切至本地识别。
 */
@Singleton
class SttCoordinator @Inject constructor(
    private val modelManager: SttModelManager,
    private val audioRecorder: AudioRecorder,
    private val pcmAudioRecorder: PcmAudioRecorder,
    private val localSherpaEngine: LocalSherpaEngine,
    private val systemSttEngine: SystemSttEngine,
    private val apiService: DinoApiService
) {
    companion object {
        private const val TAG = "SttCoordinator"
        private const val MIN_PCM_SAMPLES = 4800 // 16kHz 下约 0.3 秒
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile
    private var activeSessionEngineId: String? = null
    @Volatile
    private var activeServerAudioFile: File? = null

    private val serverMockAmplitude = MutableStateFlow(0.55f)

    val uiState: StateFlow<SttUiState> = modelManager.uiState

    val liveAmplitudeFlow: StateFlow<Float> = combine(
        pcmAudioRecorder.amplitudeFlow,
        systemSttEngine.amplitudeFlow,
        serverMockAmplitude
    ) { pcmAmp, sysAmp, srvAmp ->
        when (activeSessionEngineId) {
            null -> 0f
            SttModelManager.ENGINE_SERVER -> srvAmp
            SttModelManager.ENGINE_SYSTEM -> sysAmp
            else -> pcmAmp
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), 0f)

    /**
     * 进入写日记页面时调用：若当前选中云端 STT，静默探测一次服务端最新健康状态
     */
    suspend fun prepareForEditor() {
        modelManager.reloadLocalState()
        val st = modelManager.uiState.value
        if (st.isFeatureEnabled && st.selectedEngineId == SttModelManager.ENGINE_SERVER) {
            modelManager.refreshServerStatus(forceRefresh = false)
        }
    }

    suspend fun startSession(): SttStartOutcome {
        modelManager.reloadLocalState()
        val state = modelManager.uiState.value
        if (!state.isFeatureEnabled) {
            return SttStartOutcome.FEATURE_DISABLED
        }

        val engineId = state.effectiveEngineId
        if (engineId == SttModelManager.ENGINE_NONE) {
            return SttStartOutcome.NO_AVAILABLE_ENGINE
        }

        return when (engineId) {
            SttModelManager.ENGINE_SERVER -> {
                val file = audioRecorder.startRecording()
                if (file != null) {
                    activeSessionEngineId = engineId
                    activeServerAudioFile = file
                    DiagnosticLogger.log(TAG, "I", "已启动云端 STT 录音会话: ${file.name}")
                    SttStartOutcome.STARTED
                } else {
                    SttStartOutcome.DEVICE_START_FAILED
                }
            }

            SttModelManager.ENGINE_SYSTEM -> {
                val ok = systemSttEngine.startListening()
                if (ok) {
                    activeSessionEngineId = engineId
                    DiagnosticLogger.log(TAG, "I", "已启动系统自带语音识别会话")
                    SttStartOutcome.STARTED
                } else {
                    SttStartOutcome.DEVICE_START_FAILED
                }
            }

            else -> {
                val modelDir = modelManager.getValidLocalModelDir(engineId)
                    ?: return SttStartOutcome.NO_AVAILABLE_ENGINE
                val ok = pcmAudioRecorder.startRecording()
                if (ok) {
                    activeSessionEngineId = engineId
                    DiagnosticLogger.log(TAG, "I", "已启动手机本地离线模型 ($engineId) 16kHz PCM 采集 (${modelDir.name})")
                    SttStartOutcome.STARTED
                } else {
                    SttStartOutcome.DEVICE_START_FAILED
                }
            }
        }
    }

    suspend fun stopAndTranscribe(): Result<SttTranscribeResult> {
        val engineId = activeSessionEngineId ?: return Result.success(SttTranscribeResult(""))
        activeSessionEngineId = null

        return when (engineId) {
            SttModelManager.ENGINE_SERVER -> transcribeViaServerWithFallback()
            SttModelManager.ENGINE_SYSTEM -> systemSttEngine.stopAndAwaitResult().map { SttTranscribeResult(it) }
            else -> transcribeViaLocalSherpa(engineId).map { SttTranscribeResult(it) }
        }
    }

    private suspend fun transcribeViaServerWithFallback(): Result<SttTranscribeResult> = withContext(Dispatchers.IO) {
        val file = audioRecorder.stopRecording() ?: activeServerAudioFile
        activeServerAudioFile = null

        if (file == null || !file.exists()) {
            return@withContext Result.success(SttTranscribeResult(""))
        }
        try {
            if (file.length() < 5000L) {
                DiagnosticLogger.log(TAG, "I", "云端模式音频过短 (${file.length()} bytes)，跳过请求")
                return@withContext Result.failure(TooShortAudioException())
            }
            val reqBody = file.asRequestBody("audio/m4a".toMediaTypeOrNull())
            val part = MultipartBody.Part.createFormData("file", file.name, reqBody)
            val resp = apiService.transcribeAudio(part)
            Result.success(SttTranscribeResult(resp.text.trim()))
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "W", "云端 STT 请求异常，尝试无缝切换手机本地 STT: ${e.message}")
            modelManager.markServerSttOffline()

            // 若手机本地已下载离线模型，直接解码刚录制的 .m4a 并在本地完成本次识别，不丢失用户刚才说的话
            val localModel = modelManager.getBestDownloadedLocalModel()
            val localDir = localModel?.let { modelManager.getValidLocalModelDir(it.id) }
            if (localModel != null && localDir != null) {
                val samples = AudioPcmDecoder.decodeTo16kMonoFloat(file)
                if (samples.size >= MIN_PCM_SAMPLES) {
                    val localRes = localSherpaEngine.transcribe(
                        modelId = localModel.id,
                        engineType = localModel.engineType,
                        modelDir = localDir,
                        samples = samples
                    )
                    if (localRes.isSuccess) {
                        val txt = localRes.getOrDefault("")
                        DiagnosticLogger.log(TAG, "I", "云端故障无缝切换本地模型 (${localModel.id}) 识别成功")
                        return@withContext Result.success(
                            SttTranscribeResult(
                                text = txt,
                                fallbackNotice = "服务器语音服务异常，已自动切换至手机本地识别"
                            )
                        )
                    }
                }
            }
            Result.failure(e)
        } finally {
            try { file.delete() } catch (_: Throwable) {}
        }
    }

    private suspend fun transcribeViaLocalSherpa(modelId: String): Result<String> = withContext(Dispatchers.IO) {
        val samples = pcmAudioRecorder.stopAndGetSamples()
        if (samples.size < MIN_PCM_SAMPLES) {
            DiagnosticLogger.log(TAG, "I", "本地 PCM 采样过短 (${samples.size} samples)，跳过推理")
            return@withContext Result.failure(TooShortAudioException())
        }
        val modelItem = modelManager.uiState.value.models.firstOrNull { it.id == modelId }
        val engineType = modelItem?.engineType ?: "offline_sensevoice"
        val modelDir = modelManager.getValidLocalModelDir(modelId)
            ?: return@withContext Result.failure(IllegalStateException("本地语音模型文件不存在，请在设置中重新下载"))

        localSherpaEngine.transcribe(
            modelId = modelId,
            engineType = engineType,
            modelDir = modelDir,
            samples = samples
        )
    }

    suspend fun cancelSession() {
        val engineId = activeSessionEngineId ?: return
        activeSessionEngineId = null
        activeServerAudioFile = null
        when (engineId) {
            SttModelManager.ENGINE_SERVER -> audioRecorder.cancelRecording()
            SttModelManager.ENGINE_SYSTEM -> systemSttEngine.cancel()
            else -> pcmAudioRecorder.cancelRecording()
        }
    }
}

class TooShortAudioException : RuntimeException("说话时间太短啦，请长按说话哦～")
