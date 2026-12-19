package com.example.dinoroar.network

import kotlinx.serialization.Serializable

/**
 * 服务端免登录最新 Android 客户端版本查询响应体。
 */
@Serializable
data class AppUpdateLatestResponse(
    val has_release: Boolean = false,
    val version_code: Long? = null,
    val version_name: String? = null,
    val package_name: String? = null,
    val abi_list: List<String> = emptyList(),
    val file_name: String? = null,
    val file_size: Long = 0L,
    val sha256: String? = null,
    val release_notes: String = "",
    val uploaded_at: String? = null,
    val download_url: String? = null
)

