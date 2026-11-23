package eu.kanade.tachiyomi.extension.installer

import android.net.Uri
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.junit.jupiter.api.Test

class InstallerCancelTest {

    private val uri = mockk<Uri>()
    private val active = Installer.Entry(1, uri)
    private val queued = Installer.Entry(2, uri)

    @Test
    fun `cancelling an unknown download leaves the active install alone`() {
        Installer.findEntryToCancel(listOf(queued), active, 99) shouldBe null
    }

    @Test
    fun `cancelling a queued download selects that entry`() {
        Installer.findEntryToCancel(listOf(queued), active, 2) shouldBe queued
    }

    @Test
    fun `cancelling the active download selects it`() {
        Installer.findEntryToCancel(listOf(queued), active, 1) shouldBe active
    }

    @Test
    fun `nothing is selected when the installer is idle`() {
        Installer.findEntryToCancel(emptyList(), null, 1) shouldBe null
    }
}
