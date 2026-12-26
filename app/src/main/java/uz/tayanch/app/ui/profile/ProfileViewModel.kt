package uz.tayanch.app.ui.profile

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.LeaderboardResponse
import uz.tayanch.app.data.dto.UserProfileDto
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.SecureSessionStore
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel

data class ProfileData(
    val profile: UserProfileDto,
    val leaderboard: LeaderboardResponse,
)

data class ProfileState(
    val data: UiState<ProfileData> = UiState.Loading,
    val scope: String = "major",
    val confirmLogout: Boolean = false,
)

sealed interface ProfileIntent {
    /** The screen is in front (again): XP, reading time and badges may have changed meanwhile. */
    data object Shown : ProfileIntent
    data object Retry : ProfileIntent
    data class SelectScope(val scope: String) : ProfileIntent
    data object AskLogout : ProfileIntent
    data object CancelLogout : ProfileIntent
    data object Logout : ProfileIntent
}

sealed interface ProfileEffect {
    data object LoggedOut : ProfileEffect
}

class ProfileViewModel(
    private val repo: TayanchRepository,
    private val store: SecureSessionStore,
    private val res: ResourceProvider,
) : MviViewModel<ProfileState, ProfileIntent, ProfileEffect>(ProfileState()) {

    init {
        viewModelScope.launch { repo.refresh.collect { load() } }
    }

    override fun onIntent(intent: ProfileIntent) {
        when (intent) {
            ProfileIntent.Shown -> load(quiet = current.data is UiState.Success)
            ProfileIntent.Retry -> load()
            is ProfileIntent.SelectScope -> selectScope(intent.scope)
            ProfileIntent.AskLogout -> reduce { copy(confirmLogout = true) }
            ProfileIntent.CancelLogout -> reduce { copy(confirmLogout = false) }
            ProfileIntent.Logout -> {
                val token = store.refreshToken()
                store.clear()
                token?.let(repo::signOut)
                reduce { copy(confirmLogout = false) }
                emit(ProfileEffect.LoggedOut)
            }
        }
    }

    /** [quiet]: what is on the screen stays there until the new data comes, or for good when it does not. */
    private fun load(quiet: Boolean = false) {
        if (!quiet) reduce { copy(data = UiState.Loading) }
        val scope = current.scope
        viewModelScope.launch {
            runCatching {
                // /users/me — identity comes from the JWT, never a URL id (Pillar 10, IDOR).
                val profile = repo.getProfile()
                val board = repo.getLeaderboard(scope)
                // Overlay the real values the user entered at sign-up (encrypted prefs)
                // onto the server profile, so the screen shows THEM, not demo data.
                val name = store.fullName()
                val salary = store.expectedSalary()
                val merged = profile.copy(
                    full_name = name ?: profile.full_name,
                    expected_salary = salary ?: profile.expected_salary,
                    velocity = if (salary != null) profile.velocity.copy(target_salary = salary) else profile.velocity,
                )
                ProfileData(merged, board)
            }.fold(
                onSuccess = { loaded ->
                    if (current.scope == scope) reduce { copy(data = UiState.Success(loaded)) }
                    else load(quiet)            // the other ranking was picked meanwhile
                },
                onFailure = { e -> if (!quiet) reduce { copy(data = UiState.Error(res.error(e, R.string.error_load_profile))) } },
            )
        }
    }

    private fun selectScope(scope: String) {
        if (scope == current.scope) return
        reduce { copy(scope = scope) }
        viewModelScope.launch {
            runCatching { repo.getLeaderboard(scope) }.onSuccess { board ->
                reduce {
                    if (data is UiState.Success && this.scope == scope) copy(data = UiState.Success(data.data.copy(leaderboard = board)))
                    else this
                }
            }
        }
    }
}
