package com.example.dinoroar

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavKey
import com.example.dinoroar.data.local.ActivityStateTracker
import com.example.dinoroar.data.local.SecurePrefs

/**
 * 全局导航生命周期与安全锁屏守卫：
 * 1. 动态管理伪装游戏横屏与其余页面竖屏方向；
 * 2. 监听宿主机前后台切换，依据 [ActivityStateTracker.shouldSkipLockOnStop] 精准护航锁屏唤起；
 * 3. 启用全局最高优先级 [BackHandler]，在安全防御页与栈底直接结束 Activity，坚决防止侧滑绕过。
 */
@Composable
fun NavigationLifecycleGuard(
    backStack: MutableList<NavKey>,
    securePrefs: SecurePrefs
) {
    val context = LocalContext.current
    val currentTopKey = backStack.lastOrNull()

    LaunchedEffect(currentTopKey) {
        val activity = context as? Activity ?: return@LaunchedEffect
        activity.requestedOrientation = if (currentTopKey == CamouflageGame) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ActivityStateTracker.consumeOneShotSystemExternalJump()
            } else if (event == Lifecycle.Event.ON_STOP) {
                if (ActivityStateTracker.shouldSkipLockOnStop(hostDepth = 0)) {
                    return@LifecycleEventObserver
                }
                if (securePrefs.token != null &&
                    backStack.isNotEmpty() &&
                    backStack.last() != CamouflageGame &&
                    backStack.last() != NineGridLock
                ) {
                    if (securePrefs.isCamouflageEnabled) {
                        backStack.add(CamouflageGame)
                    } else {
                        backStack.add(NineGridLock)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 拦截物理返回键与手势侧滑返回，保护伪装游戏、锁屏及栈底页面防止绕过泄露日记内容
    val activity = context as? Activity
    BackHandler(enabled = true) {
        val last = backStack.lastOrNull()
        if (last == CamouflageGame || last == NineGridLock || last == Login || backStack.toList().size <= 1) {
            activity?.finish()
        } else {
            backStack.removeLastOrNull()
        }
    }
}

/**
 * 判断 Navigation3 页面切换是否为退栈（Pop）方向，以便选择对应的左右滑入滑出动画。
 */
fun computeIsPopNavigation(initialKey: Any, targetKey: Any, stackList: List<Any>): Boolean {
    fun Any.extractKey(): Any {
        return try {
            val keyField = this.javaClass.declaredFields.firstOrNull { it.name == "key" }
            keyField?.isAccessible = true
            keyField?.get(this) ?: this
        } catch (_: Exception) {
            this
        }
    }

    val initialInStack = stackList.indexOfFirst { it.extractKey() == initialKey }
    val targetInStack = stackList.indexOfFirst { it.extractKey() == targetKey }
    return when {
        initialInStack == -1 -> true
        targetInStack != -1 -> targetInStack < initialInStack
        else -> false
    }
}

/**
 * 构造 Navigation3 水平滑动转场动画。
 */
fun buildSlideContentTransform(isPop: Boolean): ContentTransform {
    return if (isPop) {
        ContentTransform(
            targetContentEnter = slideInHorizontally(animationSpec = tween(300)) { -it },
            initialContentExit = slideOutHorizontally(animationSpec = tween(300)) { it },
            sizeTransform = SizeTransform { _, _ -> snap() }
        )
    } else {
        ContentTransform(
            targetContentEnter = slideInHorizontally(animationSpec = tween(300)) { it },
            initialContentExit = slideOutHorizontally(animationSpec = tween(300)) { -it },
            sizeTransform = SizeTransform { _, _ -> snap() }
        )
    }
}

