package com.example.dinoroar.appupdate

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.network.AppUpdateLatestResponse
import com.example.dinoroar.network.AuthInterceptor
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.LanBypassProxySelector
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Android 客户端应用内自更新单例管理器。
 *
 * 特性：
 * - 支持 HTTP Range 断点续传、断链自动退避重连与前台 dataSync 保活服务；
 * - 锁屏或后台期间若连接中断，优雅进入 PausedForResume 并在解锁回前台 / 路由就绪后自动无缝续传；
 * - 「本次启动不再弹」与前后台/安全页标记均严格内存隔离，不落盘；
 * - 下载文件统一落 L2 `cacheDir/server_scoped/app_updates/`，冷启动自动回收旧包与残片。
 */
@Singleton
class AppUpdateManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val securePrefs: SecurePrefs,
    private val apiService: DinoApiService,
    private val authInterceptor: AuthInterceptor
) {
    companion object {
        private const val TAG = "AppUpdateManager"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hasAttemptedStartupCheck = AtomicBoolean(false)

    // 仅内存隔离状态，严禁持久化存盘
    @Volatile private var dismissedVersionCodeInSession: Long? = null
    @Volatile private var activeCall: Call? = null
    @Volatile private var downloadJob: Job? = null
    @Volatile private var isCancelRequested: Boolean = false
    @Volatile private var isAppInForeground: Boolean = true
    @Volatile private var isSafeOverlayVisible: Boolean = true

    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .proxySelector(LanBypassProxySelector)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(authInterceptor)
            .build()
    }

    private val installedVersion: Pair<Long, String> by lazy { readInstalledVersion() }

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            currentVersionCode = installedVersion.first,
            currentVersionName = installedVersion.second
        )
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<AppUpdateUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<AppUpdateUiEvent> = _events.asSharedFlow()

    init {
        scope.launch {
            val freed = AppUpdateDownloadHelper.cleanupStaleApks(
                dir = StorageDirs.appUpdatesCacheDir(context),
                currentVersionCode = installedVersion.first
            )
            if (freed > 0L) {
                DiagnosticLogger.log(TAG, "I", "冷启动自动清理旧版/残留安装包 ${freed / 1024} KB")
            }
        }
    }

    private fun readInstalledVersion(): Pair<Long, String> = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = PackageInfoCompat.getLongVersionCode(info)
        val name = info.versionName.orEmpty().ifBlank { code.toString() }
        code to name
    }.getOrDefault(0L to "0.0.0")

    private fun mapResponseToRelease(resp: AppUpdateLatestResponse): RemoteAppRelease? {
        if (!resp.has_release) return null
        val code = resp.version_code ?: return null
        val name = resp.version_name?.takeIf { it.isNotBlank() } ?: return null
        val dlUrl = resp.download_url?.takeIf { it.isNotBlank() } ?: "/api/app-update/download"
        return RemoteAppRelease(
            versionCode = code, versionName = name, packageName = resp.package_name.orEmpty(),
            abiList = resp.abi_list,
            fileName = resp.file_name?.takeIf { it.isNotBlank() } ?: "DinoRoar-v$name.apk",
            fileSize = resp.file_size, sha256 = resp.sha256.orEmpty(),
            releaseNotes = resp.release_notes, uploadedAt = resp.uploaded_at, downloadUrl = dlUrl
        )
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        isAppInForeground = inForeground
        if (inForeground) resumePausedDownloadIfNeeded()
    }

    fun onSafeOverlayChanged(isSafeOverlay: Boolean) {
        isSafeOverlayVisible = isSafeOverlay
        if (isSafeOverlay) resumePausedDownloadIfNeeded()
    }

    /** 若存在因锁屏/后台中断而挂起的断点任务，且当前处于前台安全页，则自动无缝续传。 */
    fun resumePausedDownloadIfNeeded() {
        if (!isAppInForeground || !isSafeOverlayVisible) return
        if (downloadJob?.isActive == true) return
        if (_uiState.value.downloadState is AppUpdateDownloadState.PausedForResume) {
            DiagnosticLogger.log(TAG, "I", "检测到回到前台安全页，自动从断点继续下载更新包")
            startDownload(isAutoResume = true)
        }
    }

    /** 启动后网络路由就绪时静默检查更新（单进程仅自动成功触发一次；若失败则允许后续再试）。 */
    fun checkOnStartupIfNeeded() {
        if (securePrefs.serverUrl.isNullOrBlank()) return
        if (!hasAttemptedStartupCheck.compareAndSet(false, true)) return
        scope.launch { performCheck(isManual = false) }
    }

    /** 设置页手动发起检查更新（无视“本次已忽略”标记，并给出明确结果反馈）。 */
    fun checkManually() {
        val st = _uiState.value
        when (st.downloadState) {
            is AppUpdateDownloadState.Downloading,
            is AppUpdateDownloadState.Verifying,
            is AppUpdateDownloadState.ReadyToInstall -> {
                reopenDialog()
                return
            }
            is AppUpdateDownloadState.PausedForResume -> {
                reopenDialog()
                resumePausedDownloadIfNeeded()
                return
            }
            else -> Unit
        }
        if (securePrefs.serverUrl.isNullOrBlank()) {
            _events.tryEmit(AppUpdateUiEvent.ShowToast("请先配置服务器地址后再检查更新"))
            return
        }
        if (st.isChecking) return
        scope.launch { performCheck(isManual = true) }
    }

    private suspend fun performCheck(isManual: Boolean) {
        _uiState.update { it.copy(isChecking = true) }
        try {
            val release = mapResponseToRelease(apiService.getLatestAppRelease())
            if (release == null) {
                _uiState.update { it.copy(isChecking = false, latestRelease = null, hasUpdate = false) }
                if (isManual) _events.tryEmit(AppUpdateUiEvent.ShowToast("服务端暂未发布新版安装包"))
                return
            }
            val hasUpdate = AppUpdateDownloadHelper.isRemoteNewer(installedVersion.first, release.versionCode)
            val cachedApk = if (hasUpdate) {
                AppUpdateDownloadHelper.findVerifiedCachedApk(StorageDirs.appUpdatesCacheDir(context), release)
            } else null
            val shouldPopup = hasUpdate && (isManual || dismissedVersionCodeInSession != release.versionCode)
            if (isManual && hasUpdate) dismissedVersionCodeInSession = null

            _uiState.update { state ->
                val keepCurrent = state.latestRelease?.versionCode == release.versionCode &&
                    (state.downloadState is AppUpdateDownloadState.Downloading ||
                        state.downloadState is AppUpdateDownloadState.Verifying ||
                        state.downloadState is AppUpdateDownloadState.PausedForResume)
                val nextDownloadState = when {
                    keepCurrent -> state.downloadState
                    cachedApk != null -> AppUpdateDownloadState.ReadyToInstall(cachedApk)
                    else -> AppUpdateDownloadState.Idle
                }
                state.copy(
                    isChecking = false, latestRelease = release, hasUpdate = hasUpdate,
                    downloadState = nextDownloadState,
                    showDialog = if (shouldPopup) true else state.showDialog,
                    isMinimizedToBackground = if (shouldPopup) false else state.isMinimizedToBackground,
                    pendingInstallPrompt = if (shouldPopup && cachedApk != null) true else state.pendingInstallPrompt
                )
            }
            if (isManual && !hasUpdate) {
                _events.tryEmit(AppUpdateUiEvent.ShowToast("当前已是最新版本 (v${installedVersion.second})"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            DiagnosticLogger.log(TAG, "W", "检查应用更新失败: ${e.message}")
            _uiState.update { it.copy(isChecking = false) }
            if (isManual) {
                _events.tryEmit(AppUpdateUiEvent.ShowToast("检查更新失败：${e.message ?: "网络异常"}"))
            } else {
                hasAttemptedStartupCheck.set(false)
            }
        }
    }

    /** 开始下载（支持断点续传）或直接复用已校验的 L2 缓存 APK 触发安装。 */
    fun startDownload(isAutoResume: Boolean = false) {
        val release = _uiState.value.latestRelease ?: return
        if (_uiState.value.downloadState is AppUpdateDownloadState.Downloading ||
            _uiState.value.downloadState is AppUpdateDownloadState.Verifying
        ) return
        val currentReady = _uiState.value.downloadState
        if (currentReady is AppUpdateDownloadState.ReadyToInstall && currentReady.apkFile.isFile) {
            _uiState.update { it.copy(pendingInstallPrompt = false) }
            _events.tryEmit(AppUpdateUiEvent.TriggerInstall(currentReady.apkFile))
            return
        }

        isCancelRequested = false
        val cacheDir = StorageDirs.appUpdatesCacheDir(context)
        val tempFile = AppUpdateDownloadHelper.buildTempApkFile(cacheDir, release)
        val existingBytes = if (tempFile.isFile) tempFile.length() else 0L
        val initProgress = if (release.fileSize > 0L && existingBytes > 0L) {
            (existingBytes.toFloat() / release.fileSize.toFloat()).coerceIn(0.01f, 0.99f)
        } else 0.01f
        val keepMinimized = isAutoResume && _uiState.value.isMinimizedToBackground

        _uiState.update {
            it.copy(
                downloadState = AppUpdateDownloadState.Downloading(
                    progress = initProgress, downloadedBytes = existingBytes,
                    totalBytes = release.fileSize, speedBytesPerSec = 0L
                ),
                showDialog = !keepMinimized,
                isMinimizedToBackground = keepMinimized,
                pendingInstallPrompt = false
            )
        }
        if (isAppInForeground) {
            AppUpdateDownloadService.startSafely(context)
        }

        downloadJob = scope.launch {
            val cached = AppUpdateDownloadHelper.findVerifiedCachedApk(cacheDir, release)
            if (cached != null) {
                onDownloadCompleted(cached)
                return@launch
            }
            try {
                val apkFile = AppUpdateDownloadHelper.executeApkStreamDownload(
                    httpClient = downloadHttpClient,
                    release = release,
                    targetDir = cacheDir,
                    isCancelledFlag = { isCancelRequested },
                    onBindCall = { activeCall = it },
                    onProgress = { downloaded, total, speed ->
                        val ratio = if (total > 0L) {
                            (downloaded.toFloat() / total.toFloat()).coerceIn(0.01f, 0.99f)
                        } else 0.45f
                        _uiState.update {
                            it.copy(
                                downloadState = AppUpdateDownloadState.Downloading(
                                    progress = ratio, downloadedBytes = downloaded,
                                    totalBytes = total, speedBytesPerSec = speed
                                )
                            )
                        }
                    },
                    onVerifying = {
                        _uiState.update { it.copy(downloadState = AppUpdateDownloadState.Verifying) }
                    }
                )
                onDownloadCompleted(apkFile)
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        downloadState = AppUpdateDownloadState.Idle,
                        isMinimizedToBackground = false, pendingInstallPrompt = false
                    )
                }
                _events.tryEmit(AppUpdateUiEvent.ShowToast("已取消更新包下载"))
            } catch (e: Throwable) {
                val savedBytes = if (tempFile.isFile) tempFile.length() else 0L
                val savedRatio = if (release.fileSize > 0L && savedBytes > 0L) {
                    (savedBytes.toFloat() / release.fileSize.toFloat()).coerceIn(0.01f, 0.99f)
                } else 0f
                if (!isAppInForeground || !isSafeOverlayVisible) {
                    DiagnosticLogger.log(TAG, "W", "锁屏/后台期间下载中断，保留断点 ${savedBytes}B 等待解锁自动续传: ${e.message}")
                    _uiState.update {
                        it.copy(
                            downloadState = AppUpdateDownloadState.PausedForResume(
                                progress = savedRatio, downloadedBytes = savedBytes, totalBytes = release.fileSize,
                                reason = "锁屏期间网络曾中断，解锁回到软件后将自动从断点继续下载"
                            ),
                            isMinimizedToBackground = false, showDialog = true
                        )
                    }
                } else {
                    DiagnosticLogger.log(TAG, "E", "下载 APK 失败（保留断点 ${savedBytes}B）: ${e.message}", e)
                    _uiState.update {
                        it.copy(
                            downloadState = AppUpdateDownloadState.Failed(
                                message = e.message ?: "下载失败，请检查网络后重试",
                                downloadedBytes = savedBytes
                            ),
                            isMinimizedToBackground = false, showDialog = true
                        )
                    }
                }
            } finally {
                activeCall = null
                downloadJob = null
                AppUpdateDownloadService.stopSafely(context)
            }
        }
    }

    private fun onDownloadCompleted(apkFile: File) {
        val wasMinimized = _uiState.value.isMinimizedToBackground
        _uiState.update {
            it.copy(
                downloadState = AppUpdateDownloadState.ReadyToInstall(apkFile),
                isMinimizedToBackground = false, showDialog = true, pendingInstallPrompt = wasMinimized
            )
        }
        if (wasMinimized) {
            _events.tryEmit(AppUpdateUiEvent.ShowToast("新版本安装包已下载完成，点击立即安装"))
        } else {
            _events.tryEmit(AppUpdateUiEvent.TriggerInstall(apkFile))
        }
    }

    /** 收起下载弹窗至后台继续下载。 */
    fun minimizeDownloadToBackground() {
        _uiState.update { it.copy(showDialog = false, isMinimizedToBackground = true) }
        _events.tryEmit(AppUpdateUiEvent.ShowToast("已在后台继续下载，完成后将提示安装"))
    }

    /** 取消正在进行的 APK 下载并清理全部临时残片。 */
    fun cancelDownload() {
        isCancelRequested = true
        activeCall?.cancel()
        downloadJob?.cancel(CancellationException("用户取消更新包下载"))
        AppUpdateDownloadService.stopSafely(context)
        scope.launch {
            AppUpdateDownloadHelper.cleanupOtherTempFiles(StorageDirs.appUpdatesCacheDir(context), keepTempName = null)
        }
        _uiState.update {
            it.copy(
                downloadState = AppUpdateDownloadState.Idle,
                isMinimizedToBackground = false, pendingInstallPrompt = false
            )
        }
    }

    /** 「暂不更新 / 稍后安装」：仅内存记录当前进程内不再自动弹出，不落盘。 */
    fun dismissForCurrentSession() {
        _uiState.value.latestRelease?.versionCode?.let { dismissedVersionCodeInSession = it }
        _uiState.update {
            it.copy(showDialog = false, isMinimizedToBackground = false, pendingInstallPrompt = false)
        }
    }

    /** 重新打开更新提示/下载进度/就绪安装弹窗。 */
    fun reopenDialog() {
        if (_uiState.value.latestRelease != null) {
            _uiState.update { it.copy(showDialog = true, isMinimizedToBackground = false) }
        }
    }

    /** 切换服务器或断开连接时取消下载、停止保活服务并重置更新缓存状态。 */
    fun onServerReset() {
        isCancelRequested = true
        activeCall?.cancel()
        downloadJob?.cancel(CancellationException("服务器已切换，取消旧服安装包下载"))
        activeCall = null
        downloadJob = null
        AppUpdateDownloadService.stopSafely(context)
        scope.launch {
            AppUpdateDownloadHelper.cleanupOtherTempFiles(StorageDirs.appUpdatesCacheDir(context), keepTempName = null)
        }
        dismissedVersionCodeInSession = null
        hasAttemptedStartupCheck.set(false)
        _uiState.update {
            AppUpdateUiState(currentVersionCode = installedVersion.first, currentVersionName = installedVersion.second)
        }
    }
}
