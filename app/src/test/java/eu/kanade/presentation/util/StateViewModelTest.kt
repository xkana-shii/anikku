package eu.kanade.presentation.util

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StateViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class TestViewModel : StateViewModel<Int>(0) {
        var starts = 0
        var running = false

        init {
            launchWhileActive {
                starts++
                running = true
                try {
                    // Data collectors commonly read their own state
                    state.first { it < 0 }
                    awaitCancellation()
                } finally {
                    running = false
                }
            }
        }

        fun increment() = mutableState.update { it + 1 }

        fun clear() = onCleared()
    }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `nothing runs until a screen starts`() = runTest(dispatcher) {
        val viewModel = TestViewModel()
        runCurrent()

        viewModel.starts shouldBe 0
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.running shouldBe true
        stop(viewModel)
    }

    @Test
    fun `reading its own state does not keep the collector running`() = runTest(dispatcher) {
        val viewModel = TestViewModel()
        viewModel.onScreenStarted()
        runCurrent()

        viewModel.onScreenStopped()
        advanceTimeBy(StateViewModel.ACTIVE_TIMEOUT_MILLIS + 1)
        runCurrent()

        viewModel.running shouldBe false
    }

    @Test
    fun `a configuration change does not restart the collector`() = runTest(dispatcher) {
        val viewModel = TestViewModel()
        viewModel.onScreenStarted()
        runCurrent()

        viewModel.onScreenStopped()
        advanceTimeBy(StateViewModel.ACTIVE_TIMEOUT_MILLIS - 1)
        viewModel.onScreenStarted()
        advanceTimeBy(StateViewModel.ACTIVE_TIMEOUT_MILLIS * 2)
        runCurrent()

        viewModel.starts shouldBe 1
        viewModel.running shouldBe true
        stop(viewModel)
    }

    @Test
    fun `returning to the screen restarts the collector and keeps state`() = runTest(dispatcher) {
        val viewModel = TestViewModel()
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.increment()
        viewModel.onScreenStopped()
        advanceTimeBy(StateViewModel.ACTIVE_TIMEOUT_MILLIS + 1)
        runCurrent()

        viewModel.onScreenStarted()
        runCurrent()

        viewModel.starts shouldBe 2
        viewModel.running shouldBe true
        viewModel.state.value shouldBe 1
        stop(viewModel)
    }

    @Test
    fun `a second screen keeps the collector running`() = runTest(dispatcher) {
        val viewModel = TestViewModel()
        viewModel.onScreenStarted()
        viewModel.onScreenStarted()
        runCurrent()

        viewModel.onScreenStopped()
        advanceTimeBy(StateViewModel.ACTIVE_TIMEOUT_MILLIS * 2)
        runCurrent()

        viewModel.running shouldBe true
        stop(viewModel)
    }

    private fun TestScope.stop(viewModel: TestViewModel) {
        viewModel.onScreenStopped()
        advanceTimeBy(StateViewModel.ACTIVE_TIMEOUT_MILLIS * 3)
        runCurrent()
        viewModel.clear()
        runCurrent()
    }
}
