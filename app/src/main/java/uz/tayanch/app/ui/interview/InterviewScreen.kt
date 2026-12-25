package uz.tayanch.app.ui.interview

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.ui.security.SecureScreenEffect
import uz.tayanch.app.ui.security.findActivity
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme

private val PERMISSIONS = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

private fun Context.canCall() =
    PERMISSIONS.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

/**
 * Video interview room (Agora WebRTC). The candidate waits here until an
 * interviewer accepts the request; only then are the camera and microphone asked
 * for. FLAG_SECURE is applied (Pillar 2) because the interview is confidential
 * and must not be screen-recorded.
 */
@Composable
fun InterviewScreen(onEnd: () -> Unit, vm: InterviewViewModel = koinViewModel()) {
    SecureScreenEffect(antiTapjacking = false)
    val context = LocalContext.current
    val view = LocalView.current
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) vm.join() else denied = true
    }

    LaunchedEffect(vm.phase) {
        if (vm.phase == InterviewPhase.Accepted) {
            if (context.canCall()) vm.join() else if (!denied) ask.launch(PERMISSIONS)
        }
    }
    LifecycleStartEffect(vm) {
        vm.onForeground(true)
        if (context.canCall()) vm.join()   // granted in the system settings meanwhile
        onStopOrDispose { vm.onForeground(false) }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    InterviewContent(
        phase = vm.phase,
        interviewer = vm.interviewer,
        micOn = vm.micOn,
        cameraOn = vm.cameraOn,
        permissionDenied = denied,
        onMic = vm::toggleMic,
        onCamera = vm::toggleCamera,
        onRetry = vm::start,
        onGrant = {
            val activity = context.findActivity()
            if (activity != null && PERMISSIONS.any(activity::shouldShowRequestPermissionRationale)) {
                ask.launch(PERMISSIONS)
            } else {   // the system no longer shows its dialog
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }
        },
        onEnd = onEnd,
        localVideo = { Video(it) { v -> vm.showLocal(v) } },
        remoteVideo = { uid, m -> key(uid) { Video(m) { v -> vm.showRemote(v, uid) } } },
    )
}

@Composable
private fun Video(modifier: Modifier, attach: (TextureView) -> Unit) {
    AndroidView(factory = { TextureView(it).also(attach) }, modifier = modifier)
}

@Composable
private fun InterviewContent(
    phase: InterviewPhase,
    interviewer: String?,
    micOn: Boolean,
    cameraOn: Boolean,
    permissionDenied: Boolean,
    onMic: () -> Unit,
    onCamera: () -> Unit,
    onRetry: () -> Unit,
    onGrant: () -> Unit,
    onEnd: () -> Unit,
    localVideo: @Composable (Modifier) -> Unit,
    remoteVideo: @Composable (Int, Modifier) -> Unit,
) {
    val inCall = phase as? InterviewPhase.InCall
    Box(Modifier.fillMaxSize().background(Color(0xFF0E1116))) {
        // The interviewer — fills the screen.
        val peer = inCall?.peerUid
        if (peer != null) remoteVideo(peer, Modifier.fillMaxSize())
        else Status(phase, permissionDenied, onRetry, onGrant, Modifier.align(Alignment.Center))

        if (interviewer != null) {
            Surface(
                color = Color(0xCC000000),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.statusBarsPadding().padding(16.dp).align(Alignment.TopStart),
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.interview_peer, interviewer), color = Color.White, style = MaterialTheme.typography.labelLarge)
                    if (inCall?.reconnecting == true) {
                        Text(stringResource(R.string.interview_reconnecting), color = Color(0xFFFFC107), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // Self preview (picture-in-picture, top-right).
        if (inCall != null) {
            Surface(
                color = Color(0xFF1B2230),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.statusBarsPadding().padding(16.dp).align(Alignment.TopEnd).size(110.dp, 150.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (cameraOn) localVideo(Modifier.fillMaxSize())
                    else Icon(Icons.Filled.VideocamOff, contentDescription = null, tint = Color(0xFF9AA4B2), modifier = Modifier.size(40.dp))
                    Text(stringResource(R.string.interview_you), color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp))
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (inCall != null) ControlButton(if (micOn) Icons.Filled.Mic else Icons.Filled.MicOff, stringResource(R.string.interview_mute), Color(0xFF2B313B), onMic)
            ControlButton(Icons.Filled.CallEnd, stringResource(if (inCall != null) R.string.interview_end else R.string.interview_leave), Color(0xFFD32F2F), onEnd)
            if (inCall != null) ControlButton(if (cameraOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff, stringResource(R.string.interview_camera), Color(0xFF2B313B), onCamera)
        }
    }
}

/** Everything that is not a live picture: what is happening and what to do next. */
@Composable
private fun Status(phase: InterviewPhase, permissionDenied: Boolean, onRetry: () -> Unit, onGrant: () -> Unit, modifier: Modifier) {
    val needsPermission = phase == InterviewPhase.Accepted && permissionDenied
    val text = when (phase) {
        InterviewPhase.Requesting, InterviewPhase.Connecting -> stringResource(R.string.interview_connecting)
        InterviewPhase.Waiting -> stringResource(R.string.interview_waiting)
        InterviewPhase.Accepted -> stringResource(if (needsPermission) R.string.interview_permission else R.string.interview_connecting)
        is InterviewPhase.InCall -> stringResource(R.string.interview_waiting_peer)
        is InterviewPhase.Finished -> phase.score?.let { stringResource(R.string.interview_finished_score, it) } ?: stringResource(R.string.interview_finished)
        InterviewPhase.Rejected -> stringResource(R.string.interview_rejected)
        InterviewPhase.NoVideoService -> stringResource(R.string.interview_no_service)
        is InterviewPhase.Error -> phase.message
    }
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(color = Color(0xFF2B313B), shape = CircleShape) {
            Icon(Icons.Filled.Person, contentDescription = null, tint = Color(0xFF9AA4B2), modifier = Modifier.padding(28.dp).size(64.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (needsPermission || phase is InterviewPhase.Error) {
            Spacer(Modifier.height(16.dp))
            Button(shape = TayanchControl.Shape, onClick = if (needsPermission) onGrant else onRetry) {
                Text(stringResource(if (needsPermission) R.string.interview_grant else R.string.retry))
            }
        }
    }
}

@Composable
private fun ControlButton(icon: ImageVector, label: String, bg: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(color = bg, shape = CircleShape, onClick = onClick, modifier = Modifier.size(60.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(26.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Preview(showBackground = true)
@Composable
private fun InterviewScreenPreview() {
    TayanchTheme {
        InterviewContent(
            phase = InterviewPhase.InCall(), interviewer = "Aziz Tekshiruvchi", micOn = true, cameraOn = false,
            permissionDenied = false, onMic = {}, onCamera = {}, onRetry = {}, onGrant = {}, onEnd = {},
            localVideo = {}, remoteVideo = { _, _ -> },
        )
    }
}
