package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.util.system.NetworkState
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DownloadNetworkBlockTest {

    private fun network(online: Boolean = true, wifi: Boolean = false, ethernet: Boolean = false) = NetworkState(
        isConnected = online,
        isValidated = online,
        isWifi = wifi,
        isEthernet = ethernet,
    )

    @Test
    fun `offline blocks downloads regardless of the Wi-Fi setting`() {
        network(online = false, wifi = true).downloadBlock(requireWifi = false) shouldBe DownloadNetworkBlock.OFFLINE
        network(online = false, wifi = true).downloadBlock(requireWifi = true) shouldBe DownloadNetworkBlock.OFFLINE
    }

    @Test
    fun `cellular is blocked only when Wi-Fi is required`() {
        network().downloadBlock(requireWifi = true) shouldBe DownloadNetworkBlock.WIFI_REQUIRED
        network().downloadBlock(requireWifi = false) shouldBe null
    }

    @Test
    fun `Wi-Fi and Ethernet satisfy the Wi-Fi requirement`() {
        network(wifi = true).downloadBlock(requireWifi = true) shouldBe null
        network(ethernet = true).downloadBlock(requireWifi = true) shouldBe null
    }
}
