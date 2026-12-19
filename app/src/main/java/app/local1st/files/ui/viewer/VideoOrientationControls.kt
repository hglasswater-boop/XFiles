package app.local1st.files.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ScreenLockRotation
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.local1st.files.core.prefs.VideoPlayerSettings
import app.local1st.files.ui.components.TooltipIconButton

internal enum class PlayerOrientationMode {
    AUTO,
    LOCKED,
}

/**
 * Owns the player orientation request for the whole lifetime of VideoPlayerScreen.
 *
 * This must be remembered outside the auto-hiding controls panel. Otherwise hiding the panel
 * disposes the orientation effect and immediately restores the Activity's previous orientation.
 */
internal class VideoOrientationController(
    private val activity: Activity?,
    initialMode: PlayerOrientationMode,
    private val onModeChanged: (PlayerOrientationMode) -> Unit,
) {
    var mode by mutableStateOf(initialMode)
        private set

    fun enterPlayer() {
        applyRequestedOrientation()
    }

    fun selectMode(newMode: PlayerOrientationMode) {
        mode = newMode
        onModeChanged(newMode)
        applyRequestedOrientation()
    }

    fun restore(requestedOrientation: Int) {
        activity?.requestedOrientation = requestedOrientation
    }

    private fun applyRequestedOrientation() {
        activity?.requestedOrientation = when (mode) {
            PlayerOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            PlayerOrientationMode.LOCKED -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
        }
    }
}

/**
 * Player-lifetime orientation controller.
 *
 * Video playback follows the device sensor by default, independent of the system rotation lock.
 * Locking keeps the current orientation even while the playback controls are hidden. The selected
 * lock mode is persisted and restored the next time the video player opens. Leaving the player
 * still restores the Activity's previous orientation request.
 */
@Composable
internal fun rememberVideoOrientationController(): VideoOrientationController {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val previousRequestedOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    val initialMode = remember(context) {
        if (VideoPlayerSettings.currentOrientationLocked(context)) {
            PlayerOrientationMode.LOCKED
        } else {
            PlayerOrientationMode.AUTO
        }
    }
    val controller = remember(activity, context, initialMode) {
        VideoOrientationController(
            activity = activity,
            initialMode = initialMode,
            onModeChanged = { mode ->
                VideoPlayerSettings.setOrientationLocked(
                    context,
                    mode == PlayerOrientationMode.LOCKED,
                )
            },
        )
    }

    DisposableEffect(activity, controller) {
        controller.enterPlayer()
        onDispose {
            controller.restore(previousRequestedOrientation)
        }
    }

    return controller
}

/** Single orientation-lock toggle shown beside total duration in the playback time header. */
@Composable
internal fun VideoOrientationQuickControls(
    controller: VideoOrientationController,
    onInteraction: () -> Unit,
) {
    val locked = controller.mode == PlayerOrientationMode.LOCKED

    TooltipIconButton(
        if (locked) "向きロックを解除" else "現在の向きでロック",
        if (locked) Icons.Outlined.ScreenLockRotation else Icons.Outlined.ScreenRotation,
        modifier = Modifier.size(48.dp),
        selected = locked,
    ) {
        controller.selectMode(
            if (locked) PlayerOrientationMode.AUTO else PlayerOrientationMode.LOCKED,
        )
        onInteraction()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
