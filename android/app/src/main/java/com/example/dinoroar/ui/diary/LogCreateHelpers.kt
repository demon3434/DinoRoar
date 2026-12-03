package com.example.dinoroar.ui.diary

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.R
import com.example.dinoroar.data.local.DinoConfigEntity
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.main.getDinoResource
import com.example.dinoroar.utils.FileUtils
import java.io.File

/**
 * 媒体附件区域带光晕效果的功能按钮组件，支持按下动画及禁用态样式。
 */
@Composable
fun GlassMediaButton(
    icon: String,
    text: String,
    glowColor: Color,
    textColor: Color,
    secondaryColor: Color,
    isLight: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    val resolvedTextColor = if (isLight && !appColors.isDark && textColor == Color.White) {
        val r = (glowColor.red * 0.55f).coerceIn(0f, 1f)
        val g = (glowColor.green * 0.55f).coerceIn(0f, 1f)
        val b = (glowColor.blue * 0.55f).coerceIn(0f, 1f)
        Color(r, g, b, 1f)
    } else {
        textColor
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        label = "scale"
    )

    Box(
        modifier = modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isLight) {
                    if (enabled) glowColor.copy(alpha = 0.22f) else glowColor.copy(alpha = 0.08f)
                } else {
                    if (enabled) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.02f)
                }
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = if (enabled) {
                        listOf(glowColor.copy(alpha = 0.8f), glowColor.copy(alpha = 0.35f), glowColor.copy(alpha = 0.6f))
                    } else {
                        listOf(Color.Gray.copy(alpha = 0.35f), Color.Gray.copy(alpha = 0.12f))
                    }
                ),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = LocalIndication.current
            ) {
                onClick()
            }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(text = icon, fontSize = 16.sp)
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                color = if (enabled) resolvedTextColor else secondaryColor.copy(alpha = 0.5f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

/**
 * 格式化字节数为人类可读字符串（委托全局 [FileUtils.formatFileSize]）。
 */
fun formatFileSize(bytes: Long): String = FileUtils.formatFileSize(bytes)

/**
 * 尝试自动定位用户手机上录音文件的初始浏览路径（适配主流国产录音 App 目录）。
 */
fun getInitialAudioUri(): Uri? {
    val extDir = Environment.getExternalStorageDirectory()
    val paths = listOf(
        "Recordings",
        "Sounds",
        "MIUI/sound_recorder",
        "Record"
    )
    for (path in paths) {
        val folder = File(extDir, path)
        if (folder.exists() && folder.isDirectory) {
            val docId = "primary:$path"
            try {
                return DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    docId
                )
            } catch (_: Exception) {
            }
        }
    }
    return try {
        DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Recordings"
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * 智能解析恐龙与心情组合标题（如 "😊 开心 快乐三角龙" 或 "快乐三角龙 😊 开心"），
 * 拆分为 (心情描述, 恐龙名称) 二元组，以便在 UI 中进行双色高亮渲染。
 */
fun parseMoodAndName(parts: List<String>, fullTitle: String): Pair<String, String> {
    val moodKeywords = listOf("开心", "兴奋", "得意", "期待", "惊讶", "一般", "紧张", "遗憾", "后悔", "伤心", "愤怒")
    fun isMoodPart(s: String): Boolean {
        return s.any {
            Character.getType(it) == Character.SURROGATE.toInt() ||
                Character.getType(it) == Character.OTHER_SYMBOL.toInt()
        } || moodKeywords.any { s.contains(it) }
    }

    if (parts.size >= 3) {
        val moodIndices = parts.indices.filter { isMoodPart(parts[it]) }
        if (moodIndices.isNotEmpty()) {
            val moodStr = moodIndices.map { parts[it] }.joinToString(" ")
            val nameStr = parts.indices.filterNot { moodIndices.contains(it) }.map { parts[it] }.joinToString(" ")
            return Pair(moodStr, nameStr)
        }
    } else if (parts.size == 2) {
        if (isMoodPart(parts[0])) {
            return Pair(parts[0], parts[1])
        } else if (isMoodPart(parts[1])) {
            return Pair(parts[1], parts[0])
        }
    }
    return Pair(fullTitle, "")
}

/**
 * 获取 11 档恐龙心情列表的助手方法，抽离硬编码以瘦身 UI。
 */
fun getDinoMoodList(allDinoConfigs: List<DinoConfigEntity>): List<Triple<Int, Int, String>> {
    return allDinoConfigs.map { config ->
        val resId = getDinoResource(config.id)
        val desc = "${config.moodLabel} ${config.name}\n${config.moodTip ?: ""}"
        Triple(config.id, resId, desc)
    }.ifEmpty {
        listOf(
            Triple(1, R.drawable.mood_triceratops, "快乐三角龙 😊 开心\n今天遇到了很棒的事，心里美滋滋的！"),
            Triple(2, R.drawable.mood_pterodactyl_happy, "冲天翼手龙 🤩 兴奋\n太棒啦！我要起飞咯，整个人都兴奋起来了！"),
            Triple(3, R.drawable.mood_t_rex_proud, "挺胸霸王龙 😎 得意\n哼哼，今天我超级棒，快给我竖个大拇指！"),
            Triple(4, R.drawable.mood_brachiosaurus, "大眼睛雷龙 🌟 期待\n好期待明天呀，真希望时间能过得快一点！"),
            Triple(5, R.drawable.mood_stegosaurus, "呆呆剑龙 😮 惊讶\n哇塞！真是太不可思议啦，惊掉下巴！"),
            Triple(6, R.drawable.mood_velociraptor, "佛系迅猛龙 😐 一般\n平静轻松的一天，小恐龙也在打哈欠~"),
            Triple(7, R.drawable.mood_ankylosaurus_scared, "缩壳甲龙 😰 紧张\n捏了一把汗，缩壳长出尖刺防卫一下"),
            Triple(8, R.drawable.mood_pachycephalosaurus, "叹气肿头龙 🍃 遗憾\n唉…又撞疼了大光头，真可惜"),
            Triple(9, R.drawable.mood_parasaurolophus_regret, "耷拉角副栉龙 😣 后悔\n如果当时我没有那么做，会不会更好呢…"),
            Triple(10, R.drawable.mood_spinosaurus, "细雨棘龙 😭 伤心\n小雨哗啦啦，棘龙的大背鳍也像哭泣的小伞"),
            Triple(11, R.drawable.mood_dilophosaurus, "怒火双脊龙 😡 愤怒\n吼！发怒的双脊龙褶伞张开，怒气冲天！")
        )
    }
}
