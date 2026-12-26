package uz.tayanch.app.ui.flashcard

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.CompletionStore
import uz.tayanch.app.data.dto.FlashcardDto
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.SecureClock
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.exam.Breach
import uz.tayanch.app.ui.exam.ExamPlace
import uz.tayanch.app.ui.exam.ExamReporter
import uz.tayanch.app.ui.mvi.MviViewModel

data class FlashcardState(
    val load: UiState<Unit> = UiState.Loading,
    val deck: List<FlashcardDto> = emptyList(),
    /** Indices into [deck] still to be learned, the open card first. */
    val queue: List<Int> = emptyList(),
    val flipped: Boolean = false,
    val rewardXp: Int = 0,
    val tooFastStrikes: Int = 0,
    val frozen: Boolean = false,
    val ended: Breach? = null,
) {
    val card: FlashcardDto? get() = queue.firstOrNull()?.let(deck::getOrNull)
    val isComplete: Boolean get() = deck.isNotEmpty() && queue.isEmpty()
    /** A card is open: leaving the app now breaks the deck off. */
    val running: Boolean get() = card != null && !frozen && ended == null
}

sealed interface FlashcardIntent {
    data class Load(val contentId: String) : FlashcardIntent
    data object Flip : FlashcardIntent
    data class Answer(val known: Boolean) : FlashcardIntent
    data object RestartDeck : FlashcardIntent
    data class Broken(val breach: Breach) : FlashcardIntent
}

class FlashcardViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    private val completion: CompletionStore,
    private val exam: ExamReporter,
) : MviViewModel<FlashcardState, FlashcardIntent, Nothing>(FlashcardState()) {

    private var contentId: String? = null
    private var shownAt = 0L

    override fun onIntent(intent: FlashcardIntent) {
        when (intent) {
            is FlashcardIntent.Load -> load(intent.contentId)
            FlashcardIntent.Flip -> reduce { copy(flipped = !flipped) }
            is FlashcardIntent.Answer -> answer(intent.known)
            is FlashcardIntent.Broken -> onBreach(intent.breach)
            FlashcardIntent.RestartDeck -> showCard { copy(frozen = false, tooFastStrikes = 0, queue = deck.indices.toList()) }
        }
    }

    private fun load(contentId: String) {
        if (current.deck.isNotEmpty()) return
        this.contentId = contentId
        reduce { copy(load = UiState.Loading) }
        viewModelScope.launch {
            runCatching { repo.getContent(contentId) }.fold(
                onSuccess = { detail ->
                    showCard {
                        copy(
                            load = UiState.Success(Unit),
                            deck = detail.flashcards,
                            queue = detail.flashcards.indices.toList(),
                            rewardXp = detail.reward_xp,
                        )
                    }
                },
                onFailure = { e -> reduce { copy(load = UiState.Error(res.error(e, R.string.error_load_deck))) } },
            )
        }
    }

    /** Pillar 9 — the deck does not count as learned. */
    private fun onBreach(breach: Breach) {
        if (!current.running) return
        reduce { copy(ended = breach) }
        exam.broken(ExamPlace.FLASHCARDS, breach)
    }

    /** Any change that brings up a new card: it starts face down with a fresh clock. */
    private fun showCard(change: FlashcardState.() -> FlashcardState) {
        shownAt = SecureClock.nowMonotonic()
        reduce { change().copy(flipped = false) }
    }

    /**
     * Pillar 22 (anti-farming): a "Know it" within 800ms of the card appearing is
     * biologically impossible reading speed. Three strikes freezes & resets the
     * deck so XP can't be farmed by rapid-fire swiping.
     */
    private fun answer(known: Boolean) {
        val s = current
        if (s.frozen || s.queue.isEmpty()) return
        if (known && SecureClock.nowMonotonic() - shownAt < 800) {
            val strikes = s.tooFastStrikes + 1
            reduce { copy(tooFastStrikes = strikes, frozen = strikes >= 3) }
            if (strikes >= 3) return
        }
        showCard { copy(queue = if (known) queue.drop(1) else queue.drop(1) + queue.first()) }
        // Deck cleared → mark the flashcard node completed (green check on Home).
        if (current.queue.isEmpty()) contentId?.let(completion::markCompleted)
    }
}
