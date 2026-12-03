package com.example.dinoroar.ui.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.DinoApiService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 恐龙手势解锁设置区块。
 */
@Composable
fun DinoLockSettingsSection(
    securePrefs: SecurePrefs,
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    cardBg: Color,
    onNavigateToEditPattern: () -> Unit
) {
    Text(
        text = "🔒 恐龙解锁配置列表",
        color = textPrimary,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )

    val currentPatternStr = securePrefs.lockPattern
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "🦕 当前解锁恐龙序列 (只读):",
                color = textSecondary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = currentPatternStr.split(",").joinToString(" ➔ ") { id ->
                    when (id) {
                        "1" -> "霸王龙"
                        "2" -> "三角龙"
                        "3" -> "剑龙"
                        "4" -> "翼手龙"
                        "5" -> "腕龙"
                        else -> "Dino-$id"
                    }
                },
                color = neonBlue,
                fontSize = 16.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onNavigateToEditPattern() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "✏️ 绘制修改恐龙解锁手势",
                color = textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = textSecondary
            )
        }
    }
}

/**
 * 修改账户登录密码设置区块。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangePasswordSettingsSection(
    apiService: DinoApiService,
    coroutineScope: CoroutineScope,
    onLogout: () -> Unit,
    textPrimary: Color,
    textSecondary: Color,
    neonAmber: Color,
    cardBg: Color
) {
    val context = LocalContext.current
    var oldPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    var oldVisible by remember { mutableStateOf(false) }
    var newVisible by remember { mutableStateOf(false) }
    var confirmVisible by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "🔑 修改账户登录密码",
            color = textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                PasswordInputField(
                    value = oldPassword,
                    onValueChange = { oldPassword = it },
                    label = "当前密码",
                    visible = oldVisible,
                    onToggleVisible = { oldVisible = !oldVisible },
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonAmber = neonAmber
                )
                PasswordInputField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = "新密码",
                    visible = newVisible,
                    onToggleVisible = { newVisible = !newVisible },
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonAmber = neonAmber
                )
                PasswordInputField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = "确认新密码",
                    visible = confirmVisible,
                    onToggleVisible = { confirmVisible = !confirmVisible },
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonAmber = neonAmber
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = {
                if (oldPassword.isBlank() || newPassword.isBlank() || confirmPassword.isBlank()) {
                    Toast.makeText(context, "密码输入不能为空哦！", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (newPassword != confirmPassword) {
                    Toast.makeText(context, "两次输入的新密码不一致！", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (newPassword.length < 4) {
                    Toast.makeText(context, "新密码长度不能小于 4 位！", Toast.LENGTH_SHORT).show()
                    return@Button
                }

                coroutineScope.launch {
                    isSubmitting = true
                    try {
                        val res = withContext(Dispatchers.IO) {
                            apiService.changePassword(oldPassword.trim(), newPassword.trim())
                        }
                        if (res.isSuccessful) {
                            Toast.makeText(context, "密码修改成功，请重新登录！", Toast.LENGTH_LONG).show()
                            onLogout()
                        } else {
                            val errorBody = res.errorBody()?.string() ?: ""
                            val showMsg = if (errorBody.contains("detail")) {
                                if (errorBody.contains("\"detail\":\"")) {
                                    errorBody.substringAfter("\"detail\":\"").substringBefore("\"")
                                } else {
                                    errorBody
                                }
                            } else {
                                errorBody.ifBlank { "旧密码不正确" }
                            }
                            Toast.makeText(context, "密码修改失败: $showMsg", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        Toast.makeText(context, "连接服务器失败: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        isSubmitting = false
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            enabled = !isSubmitting,
            shape = RoundedCornerShape(12.dp)
        ) {
            if (isSubmitting) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.Black, strokeWidth = 2.dp)
            } else {
                Text("保存新密码", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PasswordInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    textPrimary: Color,
    textSecondary: Color,
    neonAmber: Color
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = textSecondary) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = textSecondary) },
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    imageVector = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = null,
                    tint = textSecondary
                )
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = textPrimary,
            unfocusedTextColor = textPrimary,
            focusedBorderColor = neonAmber,
            unfocusedBorderColor = textSecondary.copy(alpha = 0.5f)
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

