package com.example.dinoroar.ui.diary

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.PersonEntity
import com.example.dinoroar.ui.main.StickerInfo
import com.example.dinoroar.ui.person.components.PersonTagChip

@Composable
fun SectionHeaderTitle(
    title: String,
    isRequired: Boolean,
    textPrimary: Color,
    modifier: Modifier = Modifier
) {
    Text(
        text = buildAnnotatedString {
            append(title)
            if (isRequired) {
                withStyle(
                    SpanStyle(
                        color = Color.Red,
                        fontWeight = FontWeight.Bold
                    )
                ) {
                    append(" *")
                }
            }
            append(":")
        },
        color = textPrimary,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        modifier = modifier
    )
}

@Composable
fun LogCreateMoodSection(
    selectedMoodDinoId: Int,
    dinos: List<Triple<Int, Int, String>>,
    cardBg: Color,
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    neonAmber: Color,
    neonGreen: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    SectionHeaderTitle(
        title = "1. 我的心情",
        isRequired = true,
        textPrimary = textPrimary,
        modifier = modifier.padding(vertical = 8.dp)
    )

    val currentSelectedDino = dinos.find { it.first == selectedMoodDinoId } ?: dinos.first()
    val currentTitle = currentSelectedDino.third.substringBefore("\n")
    val currentSubtitle = currentSelectedDino.third.substringAfter("\n", "")

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .border(1.dp, neonBlue.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(currentSelectedDino.second),
                contentDescription = selectedMoodDinoId.toString(),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.05f))
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                val parts = currentTitle.split(" ").filter { it.isNotBlank() }
                val (moodPart, namePart) = parseMoodAndName(parts, currentTitle)

                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = neonGreen, fontWeight = FontWeight.Bold)) {
                            append(moodPart)
                        }
                        if (namePart.isNotEmpty()) {
                            append(" ")
                            withStyle(SpanStyle(color = neonAmber, fontWeight = FontWeight.Bold)) {
                                append(namePart)
                            }
                        }
                    },
                    fontSize = 16.sp,
                    fontFamily = FontFamily.Monospace
                )

                if (currentSubtitle.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = currentSubtitle,
                        color = textSecondary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "修改 ➔",
                color = neonBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
fun LogCreatePersonSection(
    selectedPersons: List<PersonEntity>,
    selectedPersonUuids: Set<String>,
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    onNavigateToPersonSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SectionHeaderTitle(
            title = "2. 关联人物",
            isRequired = false,
            textPrimary = textPrimary
        )
        Text(
            text = "点击修改 ➔",
            color = neonBlue,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.clickable { onNavigateToPersonSelect() }
        )
    }
    Spacer(modifier = Modifier.height(8.dp))

    if (selectedPersons.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, neonBlue.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                .clickable { onNavigateToPersonSelect() }
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "🔍 还没有关联关系人，点此添加...", color = textSecondary, fontSize = 13.sp)
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .clickable { onNavigateToPersonSelect() }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            selectedPersons.forEach { person ->
                PersonTagChip(
                    person = person,
                    borderAlpha = 1.0f,
                    horizontalPadding = 12.dp,
                    verticalPadding = 6.dp
                )
            }
        }
    }
}

@Composable
fun LogCreateStickerSection(
    stickers: MutableList<StickerInfo>,
    stickerCacheMap: Map<Int, String>,
    serverBaseUrl: String,
    cardBg: Color,
    neonBlue: Color,
    textPrimary: Color,
    textSecondary: Color,
    canvasInstanceId: Int?,
    canvasAspectRatio: String,
    canvasImageUrl: String?,
    onSelectCanvasClick: () -> Unit,
    onSelectStickerClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSticker by remember { mutableStateOf<StickerInfo?>(null) }
    // 与画布和双排工具栏共享贴纸真实解码宽高比，保障四壁限位同源一致
    val stickerAspectMap = remember { mutableStateMapOf<String, Float>() }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "🎨 装饰我的手账贴纸:",
            color = textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(8.dp))

        StickerEditorCanvas(
            stickers = stickers,
            stickerCacheMap = stickerCacheMap,
            serverBaseUrl = serverBaseUrl,
            cardBg = cardBg,
            neonBlue = neonBlue,
            textSecondary = textSecondary,
            canvasInstanceId = canvasInstanceId,
            canvasAspectRatio = canvasAspectRatio,
            canvasImageUrl = canvasImageUrl,
            selectedSticker = selectedSticker,
            onSelectedStickerChange = { selectedSticker = it },
            stickerAspectMap = stickerAspectMap
        )

        StickerSelectionToolbarHost(
            stickers = stickers,
            selectedSticker = selectedSticker,
            stickerAspectMap = stickerAspectMap,
            canvasAspectRatio = canvasAspectRatio,
            onSelectedStickerChange = { selectedSticker = it }
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onSelectCanvasClick,
                colors = ButtonDefaults.buttonColors(containerColor = neonBlue),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text("🖼️ 背景画布", color = Color.White, fontWeight = FontWeight.Bold)
            }

            val context = LocalContext.current
            Button(
                onClick = {
                    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    val activeNetwork = connectivityManager?.activeNetwork
                    val caps = connectivityManager?.getNetworkCapabilities(activeNetwork)
                    val isConnected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

                    if (isConnected) {
                        onSelectStickerClick()
                    } else {
                        Toast.makeText(
                            context,
                            "🌐 当前处于离线状态，无法获取贴纸持有数量，暂不支持添加贴纸",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = neonBlue),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text("🎨 装饰贴纸", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun LogCreateMediaSection(
    selectedImageUrisCount: Int,
    selectedVideoUrisCount: Int,
    recordedFilesCount: Int,
    isRecording: Boolean,
    onPickImage: () -> Unit,
    onCaptureImage: () -> Unit,
    onPickVideo: () -> Unit,
    onCaptureVideo: () -> Unit,
    onPickAudio: () -> Unit,
    onToggleRecording: () -> Unit,
    textPrimary: Color,
    textSecondary: Color,
    neonRed: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeaderTitle(
            title = "6. 影音留念",
            isRequired = false,
            textPrimary = textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassMediaButton(
                    icon = "📷",
                    text = "相册图片 ($selectedImageUrisCount/9)",
                    glowColor = Color(0xFF00E5FF),
                    textColor = textPrimary,
                    secondaryColor = textSecondary,
                    isLight = false,
                    enabled = selectedImageUrisCount < 9,
                    modifier = Modifier.weight(1f).height(52.dp),
                    onClick = onPickImage
                )
                GlassMediaButton(
                    icon = "📸",
                    text = "实时拍照",
                    glowColor = Color(0xFF00B0FF),
                    textColor = Color.White,
                    secondaryColor = textSecondary,
                    isLight = true,
                    enabled = selectedImageUrisCount < 9,
                    modifier = Modifier.weight(1f).height(52.dp),
                    onClick = onCaptureImage
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassMediaButton(
                    icon = "🎥",
                    text = "文件视频 ($selectedVideoUrisCount/3)",
                    glowColor = Color(0xFFD500F9),
                    textColor = textPrimary,
                    secondaryColor = textSecondary,
                    isLight = false,
                    enabled = selectedVideoUrisCount < 3,
                    modifier = Modifier.weight(1f).height(52.dp),
                    onClick = onPickVideo
                )
                GlassMediaButton(
                    icon = "📹",
                    text = "实时录像",
                    glowColor = Color(0xFFE040FB),
                    textColor = Color.White,
                    secondaryColor = textSecondary,
                    isLight = true,
                    enabled = selectedVideoUrisCount < 3,
                    modifier = Modifier.weight(1f).height(52.dp),
                    onClick = onCaptureVideo
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GlassMediaButton(
                    icon = "📁",
                    text = "导入音频 ($recordedFilesCount/5)",
                    glowColor = Color(0xFF00E676),
                    textColor = textPrimary,
                    secondaryColor = textSecondary,
                    isLight = false,
                    enabled = recordedFilesCount < 5,
                    modifier = Modifier.weight(1f).height(52.dp),
                    onClick = onPickAudio
                )
                val isRecordingText = if (isRecording) "停止录音" else "实时录音"
                val recGlowColor = if (isRecording) neonRed else Color(0xFF00E676)
                GlassMediaButton(
                    icon = if (isRecording) "⏹" else "🎤",
                    text = isRecordingText,
                    glowColor = recGlowColor,
                    textColor = if (isRecording) neonRed else Color.White,
                    secondaryColor = textSecondary,
                    isLight = true,
                    enabled = true,
                    modifier = Modifier.weight(1f).height(52.dp),
                    onClick = onToggleRecording
                )
            }
        }
    }
}

@Composable
fun LogCreateBottomBar(
    onSaveToBase: () -> Unit,
    onSaveToTreehole: () -> Unit,
    neonAmber: Color,
    modifier: Modifier = Modifier,
    isSaving: Boolean = false
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = onSaveToTreehole,
            enabled = !isSaving,
            colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
        ) {
            Text("暂存到树洞", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }

        Button(
            onClick = onSaveToBase,
            enabled = !isSaving,
            colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
            modifier = Modifier
                .weight(1.5f)
                .height(48.dp)
        ) {
            Text("存入秘密基地", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
