/**
 * Drives the Quick check flow on the block screen:
 * Offer → Reason → Waiting → Ready → the app opens for a few minutes.
 *
 * The wait is the friction, so it only counts while the screen stays open:
 * the activity calls bind() again whenever the user comes back to it or it is
 * reused for another app, and bind() starts the flow over.
 */
package com.ultimatefocus.app.ui.blocked

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultimatefocus.app.data.repository.AppRepository
import com.ultimatefocus.app.domain.repository.QuickCheckRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface QuickCheckUiState {
    /** Excluded app, or still loading: nothing is offered. */
    data object Hidden : QuickCheckUiState
    data object NoneLeft : QuickCheckUiState

    /** Without accessibility access nothing could close the app afterwards. */
    data object NeedsAccessibility : QuickCheckUiState
    data class Offer(val passesLeft: Int) : QuickCheckUiState
    data class Reason(val text: String, val waitSeconds: Int) : QuickCheckUiState {
        val canContinue: Boolean get() = text.trim().length >= MIN_REASON_LENGTH
    }
    data class Waiting(val reason: String, val secondsLeft: Int) : QuickCheckUiState
    data class Ready(val reason: String) : QuickCheckUiState

    companion object {
        const val MIN_REASON_LENGTH = 5
    }
}

@HiltViewModel
class QuickCheckViewModel @Inject constructor(
    private val quickCheckRepository: QuickCheckRepository,
    private val appRepository: AppRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<QuickCheckUiState>(QuickCheckUiState.Hidden)
    val state: StateFlow<QuickCheckUiState> = _state.asStateFlow()

    /** Emits once the app has been launched, so the activity can finish. */
    private val _launched = Channel<Unit>(Channel.BUFFERED)
    val launched = _launched.receiveAsFlow()

    private var packageName: String = ""
    private var job: Job? = null

    fun bind(packageName: String, accessibilityGranted: Boolean) {
        this.packageName = packageName
        job?.cancel()
        _state.value = QuickCheckUiState.Hidden
        if (packageName.isBlank()) return
        job = viewModelScope.launch {
            val left = quickCheckRepository.passesLeft()
            _state.value = when {
                packageName in quickCheckRepository.observeExcluded().first() ->
                    QuickCheckUiState.Hidden
                left == 0 -> QuickCheckUiState.NoneLeft
                !accessibilityGranted -> QuickCheckUiState.NeedsAccessibility
                else -> QuickCheckUiState.Offer(left)
            }
        }
    }

    fun begin() {
        val offer = _state.value as? QuickCheckUiState.Offer ?: return
        val waitMs = QuickCheckRepository.waitMsFor(offer.passesLeft)
        _state.value = QuickCheckUiState.Reason(text = "", waitSeconds = (waitMs / 1_000L).toInt())
    }

    fun onReasonChange(text: String) {
        val current = _state.value as? QuickCheckUiState.Reason ?: return
        _state.value = current.copy(text = text.take(MAX_REASON_LENGTH))
    }

    fun confirmReason() {
        val current = _state.value as? QuickCheckUiState.Reason ?: return
        if (!current.canContinue) return
        val reason = current.text.trim()
        job?.cancel()
        job = viewModelScope.launch {
            for (left in current.waitSeconds downTo 1) {
                _state.value = QuickCheckUiState.Waiting(reason, left)
                delay(1_000L)
            }
            _state.value = QuickCheckUiState.Ready(reason)
        }
    }

    fun open() {
        if (_state.value !is QuickCheckUiState.Ready) return
        // Leave Ready at once so a double tap can't spend two passes.
        _state.value = QuickCheckUiState.Hidden
        val target = packageName
        viewModelScope.launch {
            // Resolve first: an app that can't be opened must not cost a pass.
            val app = appRepository.getInstalledApps().first()
                .firstOrNull { it.packageName == target }
            if (app != null && quickCheckRepository.startPass(target)) {
                appRepository.launchApp(app)
            }
            _launched.send(Unit)
        }
    }

    private companion object {
        const val MAX_REASON_LENGTH = 120
    }
}
