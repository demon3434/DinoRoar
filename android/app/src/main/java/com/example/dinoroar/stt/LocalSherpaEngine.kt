package com.example.dinoroar.stt

import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.media.PcmAudioRecorder
import com.k2fsa.sherpa.onnx.OfflineDolphinModelConfig
import com.k2fsa.sherpa.onnx.OfflineFireRedAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineFireRedAsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OfflineZipformerCtcModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * 手机本地 sherpa-onnx 中文语音离线推理引擎。
 * 内部通过 Mutex 串行化「加载 / 解码 / 释放」全流程，防止模型切换或清理缓存时发生 JNI 野指针崩溃。
 */
@Singleton
class LocalSherpaEngine @Inject constructor() {

    companion object {
        private const val TAG = "LocalSherpaEngine"
        private val SENSEVOICE_TAG_REGEX = Regex("<\\|.*?\\|>")
        private val HALLUCINATION_WORDS = setOf(
            "yes", "yeah", "you", "thanks", "thank you", "huh",
            "um", "ah", "sigh", "oh", "yes.", "yeah."
        )
    }

    private val engineMutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var loadedModelId: String? = null

    private fun resolveOnnxFile(modelDir: File): File? {
        val int8File = File(modelDir, "model.int8.onnx")
        if (int8File.isFile) return int8File
        val fp32File = File(modelDir, "model.onnx")
        if (fp32File.isFile) return fp32File
        return modelDir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".onnx") }
    }

    private fun resolveOnnxByKeyword(modelDir: File, keyword: String): File? {
        val candidates = modelDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".onnx") && it.name.contains(keyword, ignoreCase = true) }
            .orEmpty()
        return candidates.firstOrNull { it.name.contains("int8", ignoreCase = true) }
            ?: candidates.firstOrNull()
    }

    private fun requireSingleOnnx(modelDir: File): File {
        return resolveOnnxFile(modelDir)
            ?: throw IllegalStateException("未在 ${modelDir.name} 中找到 .onnx 模型权重文件")
    }

    private fun requireKeywordOnnx(modelDir: File, keyword: String): File {
        return resolveOnnxByKeyword(modelDir, keyword)
            ?: throw IllegalStateException("未在 ${modelDir.name} 中找到包含 '$keyword' 的 .onnx 模型权重文件")
    }

    private fun ensureLoadedLocked(
        modelId: String,
        engineType: String,
        modelDir: File
    ): OfflineRecognizer {
        val current = recognizer
        if (current != null && loadedModelId == modelId) {
            return current
        }

        releaseLocked()

        val tokensFile = File(modelDir, "tokens.txt")
        if (!tokensFile.isFile) {
            throw IllegalStateException("未在 ${modelDir.name} 中找到 tokens.txt 词表文件")
        }

        val cpuThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val modelConfig = OfflineModelConfig().apply {
            tokens = tokensFile.absolutePath
            numThreads = cpuThreads
            provider = "cpu"
            debug = false

            when (engineType) {
                "offline_paraformer" -> {
                    paraformer = OfflineParaformerModelConfig().apply {
                        model = requireSingleOnnx(modelDir).absolutePath
                    }
                    modelType = "paraformer"
                }
                "offline_whisper" -> {
                    whisper = OfflineWhisperModelConfig().apply {
                        encoder = requireKeywordOnnx(modelDir, "encoder").absolutePath
                        decoder = requireKeywordOnnx(modelDir, "decoder").absolutePath
                        language = "zh"
                        task = "transcribe"
                    }
                }
                "offline_transducer" -> {
                    transducer = OfflineTransducerModelConfig().apply {
                        encoder = requireKeywordOnnx(modelDir, "encoder").absolutePath
                        decoder = requireKeywordOnnx(modelDir, "decoder").absolutePath
                        joiner = requireKeywordOnnx(modelDir, "joiner").absolutePath
                    }
                }
                "offline_fire_red_asr" -> {
                    fireRedAsr = OfflineFireRedAsrModelConfig().apply {
                        encoder = requireKeywordOnnx(modelDir, "encoder").absolutePath
                        decoder = requireKeywordOnnx(modelDir, "decoder").absolutePath
                    }
                }
                "offline_fire_red_asr_ctc" -> {
                    fireRedAsrCtc = OfflineFireRedAsrCtcModelConfig().apply {
                        model = requireSingleOnnx(modelDir).absolutePath
                    }
                }
                "offline_dolphin" -> {
                    dolphin = OfflineDolphinModelConfig().apply {
                        model = requireSingleOnnx(modelDir).absolutePath
                    }
                }
                "offline_zipformer_ctc" -> {
                    zipformerCtc = OfflineZipformerCtcModelConfig().apply {
                        model = requireSingleOnnx(modelDir).absolutePath
                    }
                }
                else -> {
                    // 默认走 offline_sensevoice
                    senseVoice = OfflineSenseVoiceModelConfig().apply {
                        model = requireSingleOnnx(modelDir).absolutePath
                        language = "auto"
                        useInverseTextNormalization = true
                    }
                }
            }
        }

        val recConfig = OfflineRecognizerConfig().apply {
            this.modelConfig = modelConfig
        }

        val startMs = System.currentTimeMillis()
        // 传入 assetManager = null 以触发底层 newFromFile 从应用私有目录绝对路径加载
        val newRec = OfflineRecognizer(assetManager = null, config = recConfig)
        recognizer = newRec
        loadedModelId = modelId
        val costMs = System.currentTimeMillis() - startMs
        DiagnosticLogger.log(TAG, "I", "本地离线语音模型 $modelId 加载就绪 (threads=$cpuThreads, 耗时=${costMs}ms)")
        return newRec
    }

    suspend fun transcribe(
        modelId: String,
        engineType: String,
        modelDir: File,
        samples: FloatArray
    ): Result<String> = withContext(Dispatchers.Default) {
        if (samples.isEmpty()) return@withContext Result.success("")

        // 1. 计算 RMS 能量拦截纯背景底噪
        var sumSq = 0.0
        for (s in samples) {
            sumSq += (s * s).toDouble()
        }
        val rms = sqrt(sumSq / samples.size)
        if (rms < 0.003) {
            DiagnosticLogger.log(TAG, "I", "本地音频 RMS 能量过低 (${"%.6f".format(rms)})，判定为背景静音")
            return@withContext Result.success("")
        }

        engineMutex.withLock {
            try {
                val rec = ensureLoadedLocked(modelId, engineType, modelDir)
                val startDecode = System.currentTimeMillis()
                val stream = rec.createStream()
                val rawText = try {
                    stream.acceptWaveform(samples, PcmAudioRecorder.SAMPLE_RATE)
                    rec.decode(stream)
                    rec.getResult(stream).text
                } finally {
                    stream.release()
                }
                val decodeMs = System.currentTimeMillis() - startDecode

                val cleaned = SENSEVOICE_TAG_REGEX.replace(rawText, "").trim()
                DiagnosticLogger.log(
                    TAG,
                    "I",
                    "本地推理完成 ($modelId, ${decodeMs}ms): raw='$rawText' -> clean='$cleaned'"
                )

                if (cleaned.lowercase() in HALLUCINATION_WORDS && rms < 0.015) {
                    DiagnosticLogger.log(TAG, "I", "拦截微弱背景音幻觉词: '$cleaned' (RMS=${"%.6f".format(rms)})")
                    return@withLock Result.success("")
                }

                Result.success(cleaned)
            } catch (e: Throwable) {
                DiagnosticLogger.log(TAG, "E", "手机本地语音推理异常 ($modelId): ${e.message}", e)
                releaseLocked()
                Result.failure(e)
            }
        }
    }

    suspend fun release() {
        engineMutex.withLock {
            releaseLocked()
        }
    }

    suspend fun releaseIfLoaded(modelId: String) {
        engineMutex.withLock {
            if (loadedModelId == modelId) {
                releaseLocked()
            }
        }
    }

    private fun releaseLocked() {
        val rec = recognizer
        recognizer = null
        val prevId = loadedModelId
        loadedModelId = null
        if (rec != null) {
            try {
                rec.release()
                DiagnosticLogger.log(TAG, "I", "已释放手机本地离线模型内存: $prevId")
            } catch (e: Throwable) {
                DiagnosticLogger.log(TAG, "W", "释放 OfflineRecognizer 警告: ${e.message}")
            }
        }
    }
}

