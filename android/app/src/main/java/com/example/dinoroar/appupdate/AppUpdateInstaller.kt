package com.example.dinoroar.appupdate

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.dinoroar.data.local.ActivityStateTracker
import java.io.File

/**
 * Android APK 安装器与未知来源安装权限辅助工具。
 *
 * 严格协同 [ActivityStateTracker]，确保跳转系统授权页或系统包安装器返回时不误触发恐龙锁屏。
 */
object AppUpdateInstaller {

    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    /** 检查当前应用是否已具备安装未知来源 APK 的权限。 */
    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    /** 构造跳转系统「允许安装来自此来源的应用」设置页 Intent。 */
    fun createUnknownSourcesIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    /**
     * 通过 FileProvider 拉起系统包安装器。
     * 调用前先登记一次性系统外部跳转豁免，防止从安装界面返回应用时误弹锁屏。
     */
    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> {
        return runCatching {
            require(apkFile.isFile && apkFile.length() > 0L) { "安装包文件不存在或已损坏" }
            val authority = "${context.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(context, authority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ActivityStateTracker.markOneShotSystemExternalJump()
            context.startActivity(intent)
        }.onFailure {
            ActivityStateTracker.consumeOneShotSystemExternalJump()
        }
    }
}

