/**
 * Long-press menu row that rules an app in or out of Quick checks. While the
 * app is blocked it can only be ruled out: allowing passes again mid-block
 * would weaken a commitment already made.
 *
 * Resolves QuickCheckRepository through a Hilt EntryPoint so the home and
 * drawer menus can share it without each ViewModel carrying it.
 */
package com.ultimatefocus.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.ultimatefocus.app.domain.repository.QuickCheckRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface QuickCheckEntryPoint {
    fun quickCheckRepository(): QuickCheckRepository
}

@Composable
fun QuickCheckMenuRow(packageName: String, isBlocked: Boolean) {
    val context = LocalContext.current
    val repository = remember {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            QuickCheckEntryPoint::class.java,
        ).quickCheckRepository()
    }
    val excludedApps by remember { repository.observeExcluded() }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val excluded = excludedApps?.contains(packageName) ?: return

    DefaultModalAction(
        text = if (excluded) "Quick check: never" else "Quick check: allowed",
        onClick = { scope.launch { repository.setExcluded(packageName, !excluded) } },
        enabled = !(excluded && isBlocked),
        modifier = Modifier.testTag("context_menu_quick_check"),
    )
}
