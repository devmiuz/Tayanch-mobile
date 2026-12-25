package uz.tayanch.app.data.interview

import android.content.Context
import android.view.TextureView
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.RtcEngineConfig
import io.agora.rtc2.video.VideoCanvas
import kotlin.concurrent.thread
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

sealed interface CallEvent {
    data object Joined : CallEvent
    data class PeerJoined(val uid: Int) : CallEvent
    data object PeerLeft : CallEvent
    /** The network dropped; Agora keeps retrying on its own. */
    data object Reconnecting : CallEvent
    data object TokenExpiring : CallEvent
    data class Failed(val code: Int) : CallEvent
}

/** One Agora call. The App ID and the token always come from the server, never from the APK. */
class VideoCall(private val context: Context) {

    private var engine: RtcEngine? = null
    private val _events = MutableSharedFlow<CallEvent>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<CallEvent> = _events

    private val handler = object : IRtcEngineEventHandler() {
        override fun onJoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) = emit(CallEvent.Joined)
        override fun onRejoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) = emit(CallEvent.Joined)
        override fun onUserJoined(uid: Int, elapsed: Int) = emit(CallEvent.PeerJoined(uid))
        override fun onUserOffline(uid: Int, reason: Int) = emit(CallEvent.PeerLeft)
        override fun onTokenPrivilegeWillExpire(token: String?) = emit(CallEvent.TokenExpiring)
        override fun onConnectionStateChanged(state: Int, reason: Int) {
            when (state) {
                Constants.CONNECTION_STATE_RECONNECTING -> emit(CallEvent.Reconnecting)
                Constants.CONNECTION_STATE_FAILED -> emit(CallEvent.Failed(reason))
            }
        }
    }

    private fun emit(event: CallEvent) { _events.tryEmit(event) }

    fun join(appId: String, channel: String, token: String, uid: Int) {
        val rtc = RtcEngine.create(RtcEngineConfig().apply {
            mContext = this@VideoCall.context   // plain `context` is the config's own, still null
            mAppId = appId
            mEventHandler = handler
        }) ?: return emit(CallEvent.Failed(-1))   // the native library did not load
        engine = rtc
        rtc.enableVideo()
        rtc.startPreview()
        val code = rtc.joinChannel(token, channel, uid, ChannelMediaOptions().apply {
            channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION   // same mode as the web client ("rtc")
            clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
            publishCameraTrack = true
            publishMicrophoneTrack = true
        })
        if (code != 0) emit(CallEvent.Failed(code))
    }

    fun showLocal(view: TextureView) {
        engine?.setupLocalVideo(VideoCanvas(view, VideoCanvas.RENDER_MODE_HIDDEN, 0))
    }

    fun showRemote(view: TextureView, uid: Int) {
        engine?.setupRemoteVideo(VideoCanvas(view, VideoCanvas.RENDER_MODE_FIT, uid))
    }

    fun setMicOn(on: Boolean) { engine?.muteLocalAudioStream(!on) }

    /** Off also releases the camera, so its system indicator goes out. */
    fun setCameraOn(on: Boolean) { engine?.enableLocalVideo(on) }

    fun renewToken(token: String) { engine?.renewToken(token) }

    fun leave() {
        val rtc = engine ?: return
        engine = null
        rtc.leaveChannel()
        thread { RtcEngine.destroy() }   // blocks until the native threads stop
    }
}
