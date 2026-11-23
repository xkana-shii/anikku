package eu.kanade.tachiyomi.extension.util

import eu.kanade.tachiyomi.extension.model.InstallStep
import io.kotest.matchers.collections.shouldContainExactly
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

class InstallStepFlowTest {

    @Test
    fun `flow stops after the first terminal step`() = runBlocking<Unit> {
        flowOf(InstallStep.Pending, InstallStep.Downloading, InstallStep.Error, InstallStep.Installing)
            .untilInstallCompleted()
            .toList() shouldContainExactly listOf(InstallStep.Pending, InstallStep.Downloading, InstallStep.Error)
    }

    @Test
    fun `state flow collection finishes when cancelled to idle`() = runBlocking<Unit> {
        val step = MutableStateFlow(InstallStep.Idle)

        withTimeout(1_000) { step.untilInstallCompleted().toList() } shouldContainExactly listOf(InstallStep.Idle)
    }
}
