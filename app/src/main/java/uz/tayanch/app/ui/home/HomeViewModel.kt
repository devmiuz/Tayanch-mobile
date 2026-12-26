package uz.tayanch.app.ui.home

import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.CompletionStore
import uz.tayanch.app.data.Interests
import uz.tayanch.app.data.dto.LevelDto
import uz.tayanch.app.data.dto.RoadmapResponse
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.SecureSessionStore
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel

data class HomeState(
    /** The interests the user picked at onboarding (≥1; defaults to all four). */
    val interests: List<Interests.Interest>,
    val activeInterestId: String = interests.first().id,
    val roadmap: UiState<RoadmapResponse> = UiState.Loading,
    /** The level whose task PDF is being made. */
    val preparingLevelId: String? = null,
    val showNextSteps: Boolean = false,
)

sealed interface HomeIntent {
    data object Retry : HomeIntent

    /** Home shows one roadmap at a time; the switcher chips pick which interest. */
    data class SelectInterest(val id: String) : HomeIntent
    data class ShareAssignment(val level: LevelDto) : HomeIntent
    data object AssignmentShared : HomeIntent
    data object DismissNextSteps : HomeIntent
}

sealed interface HomeEffect {
    data class OpenShareSheet(val pdf: Uri) : HomeEffect
}

class HomeViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    store: SecureSessionStore,
    private val completion: CompletionStore,
    private val context: Context,
) : MviViewModel<HomeState, HomeIntent, HomeEffect>(HomeState(Interests.resolve(store.pickedInterests(), store.interestIds()))) {

    /** Raw roadmap for the active interest, before the completion overlay. */
    private var rawRoadmap: RoadmapResponse? = null

    init {
        load()
        viewModelScope.launch { repo.refresh.collect { load() } }
        // Re-overlay whenever the user finishes a content node, so the green check
        // appears immediately on return — for whichever interest is showing.
        viewModelScope.launch {
            completion.completed.collect { ids ->
                rawRoadmap?.let { raw -> reduce { copy(roadmap = UiState.Success(applyCompletion(raw, ids))) } }
            }
        }
    }

    override fun onIntent(intent: HomeIntent) {
        when (intent) {
            HomeIntent.Retry -> load()
            is HomeIntent.SelectInterest -> if (intent.id != current.activeInterestId) {
                reduce { copy(activeInterestId = intent.id) }
                load()
            }
            is HomeIntent.ShareAssignment -> makePdf(intent.level)
            HomeIntent.AssignmentShared -> reduce { copy(showNextSteps = true) }
            HomeIntent.DismissNextSteps -> reduce { copy(showNextSteps = false) }
        }
    }

    private fun load() {
        val interest = current.activeInterestId
        rawRoadmap = null
        reduce { copy(roadmap = UiState.Loading) }
        viewModelScope.launch {
            val result = runCatching { repo.getRoadmap(interest) }
            if (interest != current.activeInterestId) return@launch   // another chip was tapped meanwhile
            result.fold(
                onSuccess = { raw ->
                    rawRoadmap = raw
                    reduce { copy(roadmap = UiState.Success(applyCompletion(raw, completion.completed.value))) }
                },
                onFailure = { e -> reduce { copy(roadmap = UiState.Error(res.error(e, R.string.error_load_roadmap))) } },
            )
        }
    }

    private fun makePdf(level: LevelDto) {
        if (current.preparingLevelId != null) return
        reduce { copy(preparingLevelId = level.level_id) }
        viewModelScope.launch {
            val pdf = withContext(Dispatchers.IO) { AssignmentShare.createPdf(context, level.assignment.title) }
            reduce { copy(preparingLevelId = null) }
            emit(HomeEffect.OpenShareSheet(pdf))
        }
    }

    /** Mark a node completed if its id is in the [CompletionStore] (across interests). */
    private fun applyCompletion(roadmap: RoadmapResponse, done: Set<String>): RoadmapResponse {
        if (done.isEmpty()) return roadmap
        return roadmap.copy(
            levels = roadmap.levels.map { level ->
                level.copy(
                    topics = level.topics.map { topic ->
                        topic.copy(
                            contents = topic.contents.map { node ->
                                if (node.content_id in done && !node.is_completed) {
                                    node.copy(is_completed = true)
                                } else {
                                    node
                                }
                            },
                        )
                    },
                )
            },
        )
    }
}
