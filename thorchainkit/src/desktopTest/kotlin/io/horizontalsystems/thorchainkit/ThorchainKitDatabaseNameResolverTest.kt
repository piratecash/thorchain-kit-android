package io.horizontalsystems.thorchainkit

import io.horizontalsystems.databasenaming.DatabaseNameResolver
import io.horizontalsystems.thorchainkit.database.ThorchainDatabaseManager
import io.horizontalsystems.thorchainkit.models.Address
import io.horizontalsystems.thorchainkit.network.Network
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URL

// Android keeps the default names forever: a change here makes every existing wallet resync from scratch.
class ThorchainKitDatabaseNameResolverTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val key = ByteArray(32) { it.toByte() }
    private val offline = listOf(URL("http://127.0.0.1:1/"))
    private val address = Address.fromString("thor1gm00vwsfcp48enm4uv9e5dhm37jtd0ye27wrx0", Network.Mainnet)
    private val opaque = DatabaseNameResolver { "n${it.hashCode().toUInt()}" }
    private val dataDir: File get() = tmp.root
    private val context: PlatformContext get() = PlatformContext(dataDir)
    private val mainnetName = "thorchain-Mainnet-$WALLET"
    private val stagenetName = "thorchain-Stagenet-$WALLET"
    private val mayaName = "mayachain-MayaMainnet-$WALLET"

    @Test
    fun getMainDatabase_defaultResolver_opensLiteralName() {
        open(Network.Mainnet)

        assertEquals(setOf(mainnetName), databaseFiles())
        clear(Network.Mainnet)
    }

    @Test
    fun getMainDatabase_differentChains_namesArePairwiseDistinct() {
        val networks = listOf(Network.Mainnet, Network.Stagenet, Network.MayaMainnet)
        networks.forEach {
            open(it)
            open(it, opaque)
        }

        val defaults = listOf(mainnetName, stagenetName, mayaName)
        assertEquals((defaults + defaults.map(opaque::resolve)).toSet(), databaseFiles())
        networks.forEach {
            clear(it)
            clear(it, opaque)
        }
    }

    @Test
    fun getInstance_overrideResolver_leavesNoDefaultNameOnDisk() {
        ThorchainKit.getInstance(context, address, Network.Mainnet, WALLET, key, 15, offline, offline, null, opaque)

        assertEquals(setOf(opaque.resolve(mainnetName)), databaseFiles())
        clear(Network.Mainnet, opaque)
    }

    @Test
    fun clear_defaultResolver_removesLiteralName() {
        open(Network.Mainnet)

        clear(Network.Mainnet)

        assertFalse(File(dataDir, mainnetName).exists())
    }

    @Test
    fun clear_overrideResolver_removesResolvedNameAndKeepsDefaultOne() {
        open(Network.Mainnet, opaque)
        val foreign = File(dataDir, mainnetName).apply { writeText("x") }

        clear(Network.Mainnet, opaque)

        assertFalse(File(dataDir, opaque.resolve(mainnetName)).exists())
        assertTrue(foreign.exists())
    }

    private fun open(network: Network, nameResolver: DatabaseNameResolver = DatabaseNameResolver.Identity) {
        ThorchainDatabaseManager.getMainDatabase(context, network, WALLET, key, nameResolver)
    }

    private fun clear(network: Network, nameResolver: DatabaseNameResolver = DatabaseNameResolver.Identity) {
        ThorchainKit.clear(context, network, WALLET, nameResolver)
    }

    private fun databaseFiles(): Set<String> = dataDir.list().orEmpty()
        .filterNot { it.endsWith(".lck") || it.endsWith("-wal") || it.endsWith("-shm") }.toSet()

    private companion object {
        const val WALLET = "w1"
    }
}
