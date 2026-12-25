package uz.tayanch.app.ui.interview

import android.util.Log
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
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

class InterviewViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    private val call: VideoCall,
) : ViewModel() {

    var phase by mutableStateOf<InterviewPhase>(InterviewPhase.Requesting); private set
    var interviewer by mutableStateOf<String?>(null); private set
    var micOn by mutableStateOf(true); private set
    var cameraOn by mutableStateOf(true); private set

    private var session: InterviewSessionDto? = null
    private var polling: Job? = null

    init {
        viewModelScope.launch { call.events.collect(::onCallEvent) }
        start()
    }

    /** Sends the request (the server reuses one that is still open) and follows its status. */
    fun start() {
        call.leave()
        polling?.cancel()
        session = null
        interviewer = null
        phase = InterviewPhase.Requesting
        polling = viewModelScope.launch {
            try {
                repo.requestMockInterview()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = InterviewPhase.Error(res.error(e, R.string.error_request_failed))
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
                        phase = InterviewPhase.Error(res.error(e, R.string.error_request_failed))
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
                    phase = InterviewPhase.NoVideoService
                    return true
                }
                val first = session == null
                session = s
                interviewer = s.interviewer_name
                if (first) phase = InterviewPhase.Accepted
                return false
            }
            "COMPLETED", "REJECTED" -> {
                call.leave()
                phase = if (s.status == "COMPLETED") InterviewPhase.Finished(s.score) else InterviewPhase.Rejected
                return true
            }
            else -> {
                phase = InterviewPhase.Waiting
                return false
            }
        }
    }

    /** Called by the screen once both permissions are granted. */
    fun join() {
        val s = session ?: return
        if (phase != InterviewPhase.Accepted) return
        phase = InterviewPhase.Connecting
        runCatching {
            call.join(s.agora_app_id!!, s.channel!!, s.agora_token!!, s.uid!!)
            if (!micOn) call.setMicOn(false)         // keep the choice after a retry
            if (!cameraOn) call.setCameraOn(false)
        }.onFailure { fail(it.javaClass.simpleName) }
    }

    private fun onCallEvent(event: CallEvent) {
        when (event) {
            CallEvent.Joined ->
                phase = (phase as? InterviewPhase.InCall)?.copy(reconnecting = false) ?: InterviewPhase.InCall()
            is CallEvent.PeerJoined -> phase = InterviewPhase.InCall(peerUid = event.uid)
            CallEvent.PeerLeft -> phase = InterviewPhase.InCall()
            CallEvent.Reconnecting -> (phase as? InterviewPhase.InCall)?.let { phase = it.copy(reconnecting = true) }
            CallEvent.TokenExpiring -> session?.agora_token?.let(call::renewToken)   // polling keeps it fresh
            is CallEvent.Failed -> fail("Agora code ${event.code}")
        }
    }

    private fun fail(reason: String) {
        Log.w("Interview", "Video call failed: $reason")
        polling?.cancel()
        call.leave()
        phase = InterviewPhase.Error(res.string(R.string.interview_failed))
    }

    fun showLocal(view: TextureView) = call.showLocal(view)
    fun showRemote(view: TextureView, uid: Int) = call.showRemote(view, uid)

    fun toggleMic() { micOn = !micOn; call.setMicOn(micOn) }
    fun toggleCamera() { cameraOn = !cameraOn; call.setCameraOn(cameraOn) }

    /** The camera must not stay on while the app is in the background. */
    fun onForeground(visible: Boolean) { if (cameraOn) call.setCameraOn(visible) }

    override fun onCleared() = call.leave()

    private companion object { const val POLL_MS = 3000L }
}
