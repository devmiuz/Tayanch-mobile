package uz.tayanch.app.ui.exam

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import uz.tayanch.app.R
import uz.tayanch.app.ui.security.findActivity

/** Why a test was broken off; the names are what the server expects. */
enum class Breach(@StringRes val text: Int) {
    LEFT_APP(R.string.breach_left_app),
    PANEL(R.string.breach_panel),
    CALL(R.string.breach_call),
    SPLIT_SCREEN(R.string.breach_split_screen),
    OVERLAY(R.string.breach_overlay),
    UNPINNED(R.string.breach_unpinned),
}

/**
 * Pillar 9 — what happens on the phone around a test.
 *
 * Blocking comes first: a test runs only pinned to the screen ([askToPin]), which holds
 * back the notification panel, incoming banners, Home, Recents and other apps, and closes
 * picture-in-picture (no app can see that window by itself since Android marks it as
 * trusted). A gesture unpins and a headset can take a call, so all of it is also watched
 * ([ExamGuard]).
 */
object ExamWatch {

    /** Our windows: the activity and the dialogs a test opens itself. */
    private val windows = mutableSetOf<View>()

    /** Another app's window (a chat bubble, a screen filter) lay over ours at the last touch. */
    private var covered = false

    fun onTouch(event: MotionEvent) {
        var flags = MotionEvent.FLAG_WINDOW_IS_OBSCURED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) flags = flags or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED
        covered = event.flags and flags != 0
    }

    fun add(window: View) { windows += window }
    fun remove(window: View) { windows -= window }

    val hasFocus: Boolean get() = windows.any { it.hasWindowFocus() }

    /** What is wrong right now, focus aside. A phone that only rings is not a breach. */
    fun breach(activity: Activity): Breach? = when {
        inCall(activity) -> Breach.CALL
        activity.isInMultiWindowMode || activity.isInPictureInPictureMode -> Breach.SPLIT_SCREEN
        covered -> Breach.OVERLAY
        else -> null
    }

    /** Phone calls as well as Telegram, WhatsApp and the like; needs no permission. */
    private fun inCall(context: Context): Boolean {
        val mode = context.getSystemService(AudioManager::class.java).mode
        return mode != AudioManager.MODE_NORMAL && mode != AudioManager.MODE_RINGTONE
    }

    fun isPinned(activity: Activity) =
        activity.getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE

    /** Android puts its own question on the screen. False when this phone cannot pin apps. */
    fun askToPin(activity: Activity): Boolean = runCatching { activity.startLockTask() }.isSuccess

    fun unpin(activity: Activity) {
        if (isPinned(activity)) runCatching { activity.stopLockTask() }
    }
}

/** Dialogs and sheets of a test: without this they would look like the notification panel. */
@Composable
fun ExamWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        ExamWatch.add(view)
        onDispose { ExamWatch.remove(view) }
    }
}

/** Watches the test on the screen and reports the first breach, once, while [active]. */
@Composable
fun ExamGuard(active: Boolean, onBreach: (Breach) -> Unit) {
    val activity = LocalView.current.context.findActivity() ?: return
    val report by rememberUpdatedState(onBreach)
    val armed by rememberUpdatedState(active)
    ExamWindow()

    DisposableEffect(active) {
        val window = activity.window
        if (active) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)     // reading is not leaving
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
        }
        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(false)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        // Turning the phone is not leaving, and a call or split screen names itself.
        if (armed && !activity.isChangingConfigurations) report(ExamWatch.breach(activity) ?: Breach.LEFT_APP)
    }
    if (active) {
        LaunchedEffect(Unit) {
            var unfocused = 0
            val pinned = ExamWatch.isPinned(activity)
            while (true) {
                // Our own dialog opens and closes within one step; the panel stays.
                unfocused = if (ExamWatch.hasFocus) 0 else unfocused + 1
                val breach = ExamWatch.breach(activity)
                    ?: Breach.UNPINNED.takeIf { pinned && !ExamWatch.isPinned(activity) }
                    ?: Breach.PANEL.takeIf { unfocused >= 2 }
                if (breach != null) {
                    report(breach)
                    break
                }
                delay(250)
            }
        }
    }
}
