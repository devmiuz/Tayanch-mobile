package uz.tayanch.app.ui.mvi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

/**
 * MVI base of every screen. Data flows one way:
 *
 *   View --[I] intent--> [onIntent] --[reduce]--> one immutable state [S] --> View
 *
 * [E] is for things that happen once and are not part of the picture on screen,
 * such as leaving it; a screen that has none uses [Nothing].
 */
abstract class MviViewModel<S : Any, I : Any, E : Any>(initial: S) : ViewModel() {

    private val _state = MutableStateFlow(initial)
    val state: StateFlow<S> = _state.asStateFlow()

    private val _effects = Channel<E>(Channel.BUFFERED)
    val effects: Flow<E> = _effects.receiveAsFlow()

    /** The state right now, for decisions inside the ViewModel. */
    protected val current: S get() = _state.value

    /** The only way into the ViewModel: every user action and lifecycle event. */
    abstract fun onIntent(intent: I)

    /** The only way to change the state: the old one in, a new one out. */
    protected fun reduce(change: S.() -> S) = _state.update(change)

    protected fun emit(effect: E) { _effects.trySend(effect) }
}

/** The View's side of the state. Main.immediate keeps text fields in step with fast typing. */
@Composable
fun <S : Any> MviViewModel<S, *, *>.collectState(): S {
    val value by state.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
    return value
}

/** Handles each effect exactly once, and only while the screen is visible. */
@Composable
fun <E : Any> MviViewModel<*, *, E>.CollectEffects(onEffect: (E) -> Unit) {
    val handler by rememberUpdatedState(onEffect)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(this, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { effects.collect { handler(it) } }
    }
}
