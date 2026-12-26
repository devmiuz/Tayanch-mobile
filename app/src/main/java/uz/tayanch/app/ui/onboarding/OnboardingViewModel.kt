package uz.tayanch.app.ui.onboarding

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.InterestDto
import uz.tayanch.app.data.dto.MajorDto
import uz.tayanch.app.data.dto.OnboardingRequest
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.InputSanitizer
import uz.tayanch.app.data.security.SecureSessionStore
import uz.tayanch.app.ui.mvi.MviViewModel

data class OnboardingState(
    val majorsLoading: Boolean = true,
    val majors: List<MajorDto> = emptyList(),
    val majorQuery: String = "",
    val selectedMajor: String? = null,
    val interestsLoading: Boolean = false,
    val interests: List<InterestDto> = emptyList(),
    val selectedInterestIds: Set<String> = emptySet(),
    val interestsHasMore: Boolean = false,
    val aiGenerated: Boolean = false,
    val salary: String = "",
    val submitting: Boolean = false,
    val error: String? = null,
) {
    val filteredMajors: List<MajorDto>
        get() = if (majorQuery.isBlank()) majors else majors.filter { it.name.contains(majorQuery, ignoreCase = true) }

    /** Whether to show the "Add custom major" affordance (no close match exists). */
    val showAddMajor: Boolean
        get() = majorQuery.isNotBlank() && majors.none { it.name.equals(majorQuery.trim(), ignoreCase = true) }

    val canSubmit: Boolean
        get() = selectedMajor != null && selectedInterestIds.isNotEmpty() && (salary.toIntOrNull() ?: 0) > 0
}

sealed interface OnboardingIntent {
    data class MajorQuery(val value: String) : OnboardingIntent
    data class SelectMajor(val name: String) : OnboardingIntent
    data object AddCustomMajor : OnboardingIntent
    data class ToggleInterest(val id: String) : OnboardingIntent
    data object LoadMoreInterests : OnboardingIntent
    data class Salary(val value: String) : OnboardingIntent
    data object Submit : OnboardingIntent
}

sealed interface OnboardingEffect {
    data object Done : OnboardingEffect
}

class OnboardingViewModel(
    private val repo: TayanchRepository,
    private val store: SecureSessionStore,
    private val res: ResourceProvider,
) : MviViewModel<OnboardingState, OnboardingIntent, OnboardingEffect>(OnboardingState()) {

    private var interestsPage = 0

    init {
        loadMajors()
    }

    override fun onIntent(intent: OnboardingIntent) {
        when (intent) {
            is OnboardingIntent.MajorQuery -> reduce { copy(majorQuery = intent.value.take(60)) }
            is OnboardingIntent.SelectMajor -> selectMajor(intent.name)
            OnboardingIntent.AddCustomMajor -> addCustomMajor()
            is OnboardingIntent.ToggleInterest -> reduce {
                copy(
                    selectedInterestIds =
                        if (intent.id in selectedInterestIds) selectedInterestIds - intent.id else selectedInterestIds + intent.id,
                )
            }
            OnboardingIntent.LoadMoreInterests ->
                if (current.interestsHasMore && !current.interestsLoading) loadInterests(reset = false)
            is OnboardingIntent.Salary -> reduce { copy(salary = intent.value.filter(Char::isDigit).take(7)) }
            OnboardingIntent.Submit -> submit()
        }
    }

    private fun loadMajors() {
        viewModelScope.launch {
            runCatching { repo.getMajors() }.fold(
                onSuccess = { r -> reduce { copy(majorsLoading = false, majors = r.majors) } },
                onFailure = { e -> reduce { copy(majorsLoading = false, error = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }

    private fun selectMajor(name: String) {
        // Interests belong to one major: a new choice starts from an empty list.
        reduce { copy(selectedMajor = name, majorQuery = name, interests = emptyList(), selectedInterestIds = emptySet()) }
        loadInterests(reset = true)
    }

    /**
     * Custom major. The backend would run Levenshtein/trigram dedup before
     * inserting (so "Software Eng" maps onto "Software Engineering"); here we just
     * sanitize the raw text (Pillar 1) and treat it as the selection.
     */
    private fun addCustomMajor() {
        val clean = InputSanitizer.clean(current.majorQuery)
        if (clean.isNotBlank()) selectMajor(clean)
    }

    private fun loadInterests(reset: Boolean) {
        if (reset) interestsPage = 0
        val nextPage = interestsPage + 1
        val major = current.selectedMajor ?: return
        reduce { copy(interestsLoading = true) }
        viewModelScope.launch {
            runCatching { repo.getInterests(nextPage, major) }.fold(
                onSuccess = { resp ->
                    if (major != current.selectedMajor) return@launch   // another major was picked meanwhile
                    interestsPage = resp.page
                    reduce {
                        copy(
                            interestsLoading = false,
                            interests = if (reset) resp.interests else interests + resp.interests,
                            interestsHasMore = resp.has_more,
                            aiGenerated = resp.ai_generated,
                        )
                    }
                },
                onFailure = { e -> reduce { copy(interestsLoading = false, error = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }

    private fun submit() {
        val s = current
        if (!s.canSubmit || s.submitting) return
        reduce { copy(submitting = true, error = null) }
        viewModelScope.launch {
            runCatching {
                repo.submitOnboarding(
                    OnboardingRequest(
                        major = s.selectedMajor!!,
                        interest_ids = s.selectedInterestIds.toList(),
                        expected_salary = s.salary.toInt(),
                    ),
                )
            }.fold(
                onSuccess = {
                    // Persist the chosen interests — they drive the Home roadmap,
                    // the global quiz and the Arena deck.
                    store.saveInterests(s.interests.filter { it.id in s.selectedInterestIds })
                    // Persist the expected salary (encrypted) for the Profile screen.
                    store.saveExpectedSalary(s.salary.toInt())
                    store.isOnboarded = true
                    reduce { copy(submitting = false) }
                    emit(OnboardingEffect.Done)
                },
                onFailure = { e -> reduce { copy(submitting = false, error = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }
}
