package uz.tayanch.app.ui.mvi

import kotlinx.coroutines.delay
import uz.tayanch.app.data.security.SecureClock

/**
 * Pillar 4 — reports the seconds left until zero and then returns. Measured from
 * elapsedRealtime, so changing the phone's clock does not add time.
 */
suspend fun countdown(seconds: Int, onTick: (left: Int) -> Unit) {
    val start = SecureClock.nowMonotonic()
    while (true) {
        val left = (seconds - ((SecureClock.nowMonotonic() - start) / 1000).toInt()).coerceAtLeast(0)
        onTick(left)
        if (left == 0) return
        delay(250)
    }
}
