package uz.tayanch.app.ui.content

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.CompletionStore
import uz.tayanch.app.data.dto.ContentDetailDto
import uz.tayanch.app.data.dto.ContentType
import uz.tayanch.app.data.dto.ReadingSessionRequest
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.SecureClock
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel

private const val DEMO_MS_PER_MINUTE = 5_000L // scaled down so the demo isn't tedious
private const val WEBLINK_MIN_MS = 300_000L // external articles need real reading time: ≥5 minutes
private const val EXIT_DISMISS_MS = 200L // let the dialog fade out before the screen slides away
private const val VIDEO_DONE_FRACTION = 0.9f // watched ≥90% counts as completed
private const val TICK_MS = 200L
private const val MAX_IDLE_PROMPTS = 3
private const val MIN_VISIT_MS = 3_000L // opened by mistake: not a reading session

data class ContentState(
    val content: UiState<ContentDetailDto> = UiState.Loading,
    /** Reading: focused time so far and the time the article asks for. */
    val focusedMs: Long = 0,
    val targetMs: Long = 0,
    /** Video: the real clip's length and position, and the time actually watched. */
    val durationSec: Int = 0,
    val positionSec: Int = 0,
    val watchedSec: Int = 0,
    val requiredSec: Int = 0,
    val showIdlePrompt: Boolean = false,
    val askLeave: Boolean = false,
) {
    val isVideo: Boolean get() = (content as? UiState.Success)?.data?.type == ContentType.VIDEO
    val progress: Float
        get() = when {
            isVideo -> if (requiredSec > 0) watchedSec.toFloat() / requiredSec else 0f
            targetMs > 0 -> focusedMs.toFloat() / targetMs
            else -> 0f
        }.coerceIn(0f, 1f)
    val completed: Boolean
        get() = if (isVideo) requiredSec in 1..watchedSec else targetMs in 1..focusedMs
}

sealed interface ContentIntent {
    data class Load(val contentId: String) : ContentIntent
    data class VideoProgress(val positionSec: Int, val durationSec: Int) : ContentIntent
    /** Any touch on the article: the reader is still there. */
    data object Touched : ContentIntent
    data class Visible(val visible: Boolean) : ContentIntent
    data object ImHere : ContentIntent
    /** Back, "finish" and "leave": earns the XP when completed, otherwise asks first. */
    data object Close : ContentIntent
    data object Stay : ContentIntent
    data object ConfirmLeave : ContentIntent
}

sealed interface ContentEffect {
    data object Finish : ContentEffect
}

class ContentViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    private val completion: CompletionStore,
) : MviViewModel<ContentState, ContentIntent, ContentEffect>(ContentState()) {

    private var contentId: String? = null
    private var visible = true
    private var lastTouch = 0L
    private var idlePrompts = 0
    private var closing = false

    /** Reported to the server when the article is closed. */
    private var readMs = 0L
    private var distractions = 0

    override fun onIntent(intent: ContentIntent) {
        when (intent) {
            is ContentIntent.Load -> load(intent.contentId)
            is ContentIntent.VideoProgress -> reduce { watched(intent) }
            ContentIntent.Touched -> touched()
            is ContentIntent.Visible -> {
                if (visible && !intent.visible && !closing) distractions++
                visible = intent.visible
                if (visible) touched()
            }
            ContentIntent.ImHere -> {
                touched()
                idlePrompts++
                reduce { copy(showIdlePrompt = false) }
            }
            ContentIntent.Close -> close()
            ContentIntent.Stay -> reduce { copy(askLeave = false) }
            ContentIntent.ConfirmLeave -> leave(afterMs = EXIT_DISMISS_MS)
        }
    }

    private fun touched() { lastTouch = SecureClock.nowMonotonic() }

    private fun load(id: String) {
        if (contentId == id && current.content is UiState.Success) return
        contentId = id
        reduce { copy(content = UiState.Loading) }
        viewModelScope.launch {
            runCatching { repo.getContent(id) }.fold(
                onSuccess = { c ->
                    reduce { ContentState(content = UiState.Success(c), targetMs = readingMs(c)) }
                    if (c.type != ContentType.VIDEO) trackFocus()
                },
                onFailure = { e -> reduce { copy(content = UiState.Error(res.error(e, R.string.error_load_content))) } },
            )
        }
    }

    /**
     * External articles require genuine reading time (≥5 min); native/markdown
     * articles stay on the compressed demo scale.
     */
    private fun readingMs(c: ContentDetailDto): Long =
        maxOf(if (c.type == ContentType.WEBLINK) WEBLINK_MIN_MS else 15_000L, c.estimated_minutes * DEMO_MS_PER_MINUTE)

    /**
     * Pillar 22 — Proof-of-Presence: time accrues only while the screen is visible
     * and the reader interacts. The idle prompt is paced to the learn time: at most
     * three times, no sooner than every (learn time / 3) of inactivity.
     */
    private suspend fun trackFocus() {
        touched()
        var wasIdle = false
        while (true) {
            delay(TICK_MS)
            // The exit dialog suspends both the clock and the "still here?" prompt.
            if (current.askLeave) touched()
            val idle = SecureClock.nowMonotonic() - lastTouch > current.targetMs / 3
            val counts = visible && !idle && !current.askLeave
            if (counts) readMs += TICK_MS
            if (current.completed) continue     // the goal is reached: only the real time still counts
            if (visible && idle && !wasIdle) distractions++
            wasIdle = idle
            reduce {
                copy(
                    focusedMs = if (counts) focusedMs + TICK_MS else focusedMs,
                    showIdlePrompt = idle && idlePrompts < MAX_IDLE_PROMPTS,
                )
            }
        }
    }

    /**
     * Completion is gated on time ACTUALLY watched, not the current position: only
     * normal ~1s advances count, so dragging the scrubber earns nothing. The goal is
     * the intended minutes (estimated_minutes) or 90% of a shorter clip.
     */
    private fun ContentState.watched(p: ContentIntent.VideoProgress): ContentState {
        val video = (content as? UiState.Success)?.data ?: return this
        val step = p.positionSec - positionSec
        val length = if (p.durationSec > 0) p.durationSec else durationSec
        return copy(
            durationSec = length,
            positionSec = p.positionSec,
            watchedSec = if (step in 1..2) watchedSec + step else watchedSec,
            requiredSec = minOf((length * VIDEO_DONE_FRACTION).toInt(), maxOf(video.estimated_minutes, 1) * 60),
        )
    }

    private fun close() {
        if (!current.completed) {
            reduce { copy(askLeave = true, showIdlePrompt = false) }
            return
        }
        contentId?.let(completion::markCompleted)   // not reached on a forfeit
        leave()
    }

    override fun onCleared() {
        val id = contentId ?: return
        if (readMs < MIN_VISIT_MS) return       // videos are not timed here and stay at zero
        repo.reportReading(id, ReadingSessionRequest((readMs / 1000).toInt(), distractions, current.completed))
    }

    private fun leave(afterMs: Long = 0) {
        if (closing) return
        closing = true
        reduce { copy(askLeave = false) }
        viewModelScope.launch {
            delay(afterMs)
            emit(ContentEffect.Finish)
        }
    }
}
