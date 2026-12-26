/**
 * Quick check part of the block screen: a quiet link at first, then the
 * reason field, the wait, and the final button. Stateless; see
 * QuickCheckViewModel for the flow.
 */
package com.ultimatefocus.app.ui.blocked

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ultimatefocus.app.domain.repository.QuickCheckRepository.Companion.PASS_MINUTES
import com.ultimatefocus.app.ui.components.MinimalTextField

@Composable
fun QuickCheckSection(
    state: QuickCheckUiState,
    appLabel: String,
    onBegin: () -> Unit,
    onReasonChange: (String) -> Unit,
    onConfirmReason: () -> Unit,
    onOpen: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("quick_check_section"),
    ) {
        when (state) {
            QuickCheckUiState.Hidden -> Unit
            QuickCheckUiState.NoneLeft -> Hint("No quick checks left until 05:00.")
            QuickCheckUiState.NeedsAccessibility ->
                Hint("Quick check needs Accessibility access, so it can close the app in time.")
            is QuickCheckUiState.Offer -> Action(
                text = "Quick check (${state.passesLeft} left)",
                testTag = "quick_check_begin",
                onClick = onBegin,
            )
            is QuickCheckUiState.Reason -> {
                Hint("What do you need to check?")
                MinimalTextField(
                    value = state.text,
                    onValueChange = onReasonChange,
                    placeholder = "One specific thing",
                    testTag = "quick_check_reason",
                )
                Action(
                    text = "Wait ${state.waitSeconds} s, then open",
                    testTag = "quick_check_confirm_reason",
                    enabled = state.canContinue,
                    onClick = onConfirmReason,
                )
            }
            is QuickCheckUiState.Waiting -> {
                KeepScreenOn()
                Reason(state.reason)
                Hint("Still need it? Ready in ${state.secondsLeft} s. Leaving starts over.")
            }
            is QuickCheckUiState.Ready -> {
                Reason(state.reason)
                Action(
                    text = "Open $appLabel for $PASS_MINUTES min",
                    testTag = "quick_check_open",
                    onClick = onOpen,
                )
                Hint("It closes by itself and can't be extended.")
            }
        }
    }
}

/** A sleeping screen counts as leaving, which would restart the wait. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun Reason(text: String) {
    Text(
        text = "\u201C$text\u201D",
        fontSize = 18.sp,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        fontSize = 14.sp,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Action(
    text: String,
    testTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.8f else 0.4f),
        )
    }
}
