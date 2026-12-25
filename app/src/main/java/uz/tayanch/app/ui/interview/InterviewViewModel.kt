package uz.tayanch.app.ui.interview

import android.util.Log
import android.view.TextureView
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.DEV_AGORA_APP_ID
import uz.tayanch.app.data.dto.InterviewSessionDto
import uz.tayanch.app.data.interview.CallEvent
import uz.tayanch.app.data.interview.VideoCall
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.ui.mvi.MviViewModel

sealed interface InterviewPhase {
    data object Requesting : InterviewPhase
    /** In the interviewers' queue. */
    data object Waiting : InterviewPhase
    /** Accepted: the screen now asks for the camera and microphone. */
    data object Accepted : InterviewPhase
    data object Connecting : InterviewPhase
    /** In the channel; [peerUid] is null until the interviewer is there too. */
    data class InCall(val peerUid: Int? = null, val reconnecting: Boolean = false) : InterviewPhase
    data class Finished(val score: Int?) : InterviewPhase
    data object Rejected : InterviewPhase
    /** The server (or the offline demo) has no Agora account. */
    data object NoVideoService : InterviewPhase
    data class Error(val message: String) : InterviewPhase
}

data class InterviewState(
    val phase: InterviewPhase = InterviewPhase.Requesting,
    val interviewer: String? = null,
    val micOn: Boolean = true,
    val cameraOn: Boolean = true,
    val permissionDenied: Boolean = false,
)

sealed interface InterviewIntent {
    data object Retry : InterviewIntent
    data object PermissionsGranted : InterviewIntent
    data object PermissionsDenied : InterviewIntent
    data object ToggleMic : InterviewIntent
    data object ToggleCamera : InterviewIntent
    data class Foreground(val visible: Boolean) : InterviewIntent
    data class LocalVideoReady(val view: TextureView) : InterviewIntent
    data class RemoteVideoReady(val view: TextureView, val uid: Int) : InterviewIntent
}

sealed interface InterviewEffect {
    /** The interviewer has accepted: time for the camera and microphone. */
    data object AskPermissions : InterviewEffect
}

class InterviewViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    private val call: VideoCall,
) : MviViewModel<InterviewState, InterviewIntent, InterviewEffect>(InterviewState()) {

    private var session: InterviewSessionDto? = null
    private var polling: Job? = null

    init {
        viewModelScope.launch { call.events.collect(::onCallEvent) }
        start()
    }

    override fun onIntent(intent: InterviewIntent) {
        when (intent) {
            InterviewIntent.Retry -> start()
            InterviewIntent.PermissionsGranted -> join()
            InterviewIntent.PermissionsDenied -> reduce { copy(permissionDenied = true) }
            InterviewIntent.ToggleMic -> {
                reduce { copy(micOn = !micOn) }
                call.setMicOn(current.micOn)
            }
            InterviewIntent.ToggleCamera -> {
                reduce { copy(cameraOn = !cameraOn) }
                call.setCameraOn(current.cameraOn)
            }
            // The camera must not stay on while the app is in the background.
            is InterviewIntent.Foreground -> if (current.cameraOn) call.setCameraOn(intent.visible)
            is InterviewIntent.LocalVideoReady -> call.showLocal(intent.view)
            is InterviewIntent.RemoteVideoReady -> call.showRemote(intent.view, intent.uid)
        }
    }

    private fun show(phase: InterviewPhase) = reduce { copy(phase = phase) }

    /** Sends the request (the server reuses one that is still open) and follows its status. */
    private fun start() {
        call.leave()
        polling?.cancel()
        session = null
        reduce { copy(phase = InterviewPhase.Requesting, interviewer = null) }
        polling = viewModelScope.launch {
            try {
                repo.requestMockInterview()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show(InterviewPhase.Error(res.error(e, R.string.error_request_failed)))
                return@launch
            }
            while (true) {
                try {
                    if (onSession(repo.getInterviewSession())) return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A lost poll must not end a running call; the next one may succeed.
                    if (session == null) {
                        show(InterviewPhase.Error(res.error(e, R.string.error_request_failed)))
                        return@launch
                    }
                }
                delay(POLL_MS)
            }
        }
    }

    /** True once the interview is over and there is nothing left to follow. */
    private fun onSession(s: InterviewSessionDto): Boolean {
        when (s.status) {
            "ACCEPTED" -> {
                if (s.agora_app_id == DEV_AGORA_APP_ID) {
                    show(InterviewPhase.NoVideoService)
                    return true
                }
                val first = session == null
                session = s
                reduce { copy(interviewer = s.interviewer_name) }
                if (first) {
                    show(InterviewPhase.Accepted)
                    emit(InterviewEffect.AskPermissions)
                }
                return false
            }
            "COMPLETED", "REJECTED" -> {
                call.leave()
                show(if (s.status == "COMPLETED") InterviewPhase.Finished(s.score) else InterviewPhase.Rejected)
                return true
            }
            else -> {
                show(InterviewPhase.Waiting)
                return false
            }
        }
    }

    private fun join() {
        val s = session ?: return
        if (current.phase != InterviewPhase.Accepted) return
        show(InterviewPhase.Connecting)
        runCatching {
            call.join(s.agora_app_id!!, s.channel!!, s.agora_token!!, s.uid!!)
            if (!current.micOn) call.setMicOn(false)         // keep the choice after a retry
            if (!current.cameraOn) call.setCameraOn(false)
        }.onFailure { fail(it.javaClass.simpleName) }
    }

    private fun onCallEvent(event: CallEvent) {
        when (event) {
            CallEvent.Joined ->
                show((current.phase as? InterviewPhase.InCall)?.copy(reconnecting = false) ?: InterviewPhase.InCall())
            is CallEvent.PeerJoined -> show(InterviewPhase.InCall(peerUid = event.uid))
            CallEvent.PeerLeft -> show(InterviewPhase.InCall())
            CallEvent.Reconnecting -> (current.phase as? InterviewPhase.InCall)?.let { show(it.copy(reconnecting = true)) }
            CallEvent.TokenExpiring -> session?.agora_token?.let(call::renewToken)   // polling keeps it fresh
            is CallEvent.Failed -> fail("Agora code ${event.code}")
        }
    }

    private fun fail(reason: String) {
        Log.w("Interview", "Video call failed: $reason")
        polling?.cancel()
        call.leave()
        show(InterviewPhase.Error(res.string(R.string.interview_failed)))
    }

    override fun onCleared() = call.leave()

    private companion object { const val POLL_MS = 3000L }
}
