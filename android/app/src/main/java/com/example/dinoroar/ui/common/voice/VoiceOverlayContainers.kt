package com.example.dinoroar.ui.common.voice

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.example.dinoroar.theme.LocalAppColors

/**
 * 同窗 IME 自适应底部抽屉容器（替代独立窗口 ModalBottomSheet）：
 * - 抽屉本体与底部 `DinoVoiceIslandOverlay` 共享同一宿主窗口，彻底根治跨窗遮挡与 IME 上推错位；
 * - 软键盘弹出时，抽屉自动收缩可视区并随 `.imePadding()` 上移，灵动岛悬浮于键盘正上方；
 * - 抽屉内请为底层滚动区保留至少 `84.dp` 底部留白，确保末行内容不被右下胶囊挡住。
 */
@Composable
fun VoiceEnabledBottomSheetOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    voiceController: VoiceInputController,
    maxTopGap: Dp = 44.dp,
    containerColor: Color = LocalAppColors.current.darkBg,
    content: @Composable ColumnScope.() -> Unit
) {
    if (!visible) return

    BackHandler(enabled = true) {
        onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = maxTopGap)
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = true,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 })
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = containerColor,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    shadowElevation = 18.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // 顶部拖拽条指示器
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 6.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(38.dp)
                                    .height(4.dp)
                                    .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(2.dp))
                            )
                        }
                        content()
                    }
                }
            }
        }

        // 同窗兄弟浮层：灵动岛紧贴输入法或抽屉右下角，不压扁抽屉布局
        DinoVoiceIslandOverlay(
            controller = voiceController,
            visible = visible,
            idleBottomPadding = 14.dp,
            idleEndPadding = 16.dp
        )
    }
}

/**
 * 全宽同窗文本输入弹窗容器：
 * 将 `DialogWindow` 配置为 `adjustResize` + edge-to-edge，并在弹窗底部叠加避让 IME 的语音灵动岛。
 */
@Composable
fun VoiceEnabledDialogContainer(
    onDismiss: () -> Unit,
    voiceController: VoiceInputController,
    cardContainerColor: Color = LocalAppColors.current.cardBg,
    borderColor: Color = LocalAppColors.current.neonBlue.copy(alpha = 0.28f),
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { win ->
                WindowCompat.setDecorFitsSystemWindows(win, false)
                @Suppress("DEPRECATION")
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 74.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = cardContainerColor,
                    border = BorderStroke(1.dp, borderColor),
                    shadowElevation = 16.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        content = content
                    )
                }
            }

            DinoVoiceIslandOverlay(
                controller = voiceController,
                visible = true,
                idleBottomPadding = 16.dp,
                idleEndPadding = 18.dp
            )
        }
    }
}
