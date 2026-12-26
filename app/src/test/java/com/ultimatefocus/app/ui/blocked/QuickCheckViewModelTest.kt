/** Flow of a Quick check: reason first, then the full wait, then one pass. */
package com.ultimatefocus.app.ui.blocked

import android.content.ComponentName
import com.ultimatefocus.app.data.repository.FakeAppRepository
import com.ultimatefocus.app.domain.model.AppInfo
import com.ultimatefocus.app.domain.repository.FakeQuickCheckRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickCheckViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val passes = FakeQuickCheckRepository()
    private val apps = FakeAppRepository()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = QuickCheckViewModel(passes, apps)

    private fun QuickCheckViewModel.submitReason() {
        begin()
        onReasonChange("bank code")
        confirmReason()
    }

    @Test
    fun `opens only after the full wait and spends one pass`() = runTest(dispatcher) {
        apps.setApps(
            listOf(
                AppInfo(
                    packageName = "com.a",
                    label = "A",
                    componentName = ComponentName("com.a", "com.a.Main"),
                ),
            ),
        )
        val vm = viewModel()
        vm.bind("com.a", accessibilityGranted = true)
        runCurrent()
        assertEquals(QuickCheckUiState.Offer(2), vm.state.value)

        vm.submitReason()
        advanceTimeBy(29_999L)
        assertTrue(vm.state.value is QuickCheckUiState.Waiting)
        vm.open()
        assertEquals(2, passes.left)

        advanceTimeBy(2L)
        assertEquals(QuickCheckUiState.Ready("bank code"), vm.state.value)
        vm.open()
        vm.open()
        runCurrent()
        assertEquals(1, passes.left)
    }

    @Test
    fun `second pass waits two minutes`() = runTest(dispatcher) {
        passes.left = 1
        val vm = viewModel()
        vm.bind("com.a", accessibilityGranted = true)
        runCurrent()
        vm.submitReason()
        advanceTimeBy(119_999L)
        assertTrue(vm.state.value is QuickCheckUiState.Waiting)
        advanceTimeBy(2L)
        assertTrue(vm.state.value is QuickCheckUiState.Ready)
    }

    @Test
    fun `coming back to the screen starts the wait over`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.bind("com.a", accessibilityGranted = true)
        runCurrent()
        vm.submitReason()
        advanceTimeBy(20_000L)
        vm.bind("com.a", accessibilityGranted = true)
        advanceTimeBy(60_000L)
        assertEquals(QuickCheckUiState.Offer(2), vm.state.value)
    }

    @Test
    fun `offers nothing usable when spent, excluded or unenforceable`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.bind("com.a", accessibilityGranted = false)
        runCurrent()
        assertEquals(QuickCheckUiState.NeedsAccessibility, vm.state.value)

        passes.setExcluded("com.a", true)
        vm.bind("com.a", accessibilityGranted = true)
        runCurrent()
        assertEquals(QuickCheckUiState.Hidden, vm.state.value)

        passes.left = 0
        vm.bind("com.b", accessibilityGranted = true)
        runCurrent()
        assertEquals(QuickCheckUiState.NoneLeft, vm.state.value)
    }
}
