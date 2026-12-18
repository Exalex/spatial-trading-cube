package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.Quat4
import com.picoapp.spatialtradingcube.contract.SculptureMode
import com.picoapp.spatialtradingcube.contract.SpatialArtTheme
import com.picoapp.spatialtradingcube.contract.TradingAction
import com.picoapp.spatialtradingcube.contract.VaultPresentationMode
import com.picoapp.spatialtradingcube.contract.VaultWorldPose
import com.picoapp.spatialtradingcube.contract.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultPersistenceStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun atomicJsonRoundTripPreservesVaultPoseModeAndAll12Slabs() {
        val dir = tempFolder.newFolder("vault_persist")
        val store = VaultPersistenceStore.forDirectory(dir)

        val slabs = (0 until 18).map { i ->
            val pulled = (i == 0 || i == 2 || i == 14)
            PersistedSlabPose(
                slotIndex = i,
                symbol = MarketSimulatorEngine.SYMBOL_CATALOG[i].symbol,
                isPulledOut = pulled,
                customPos = if (pulled) Vec3(-0.30f + i * 0.05f, 1.48f, -0.96f) else null,
                customRot = if (pulled) Quat4(0.02f, 0.14f, -0.01f, 0.99f) else null,
                anchorUuid = if (pulled) "anchor-slab-$i" else null,
            )
        }

        val original = PersistedVaultSnapshot(
            version = PersistedVaultSnapshot.SCHEMA_VERSION,
            presentationMode = VaultPresentationMode.FLOATING_WINDOWS,
            activeSlotIndex = 2,
            vaultPose = VaultWorldPose(
                pos = Vec3(0.12f, 1.22f, -1.08f),
                rot = Quat4(0.0f, 0.087f, 0.0f, 0.996f),
                anchorUuid = "anchor-vault-main",
            ),
            slabs = slabs,
            savedAtMs = 1_765_000_123_456L,
        )

        assertTrue(store.save(original))

        // Atomic write must leave vault_poses.json cleanly and remove any .tmp artifact
        val targetFile = File(dir, VaultPersistenceStore.DEFAULT_FILE_NAME)
        val tmpFile = File(dir, "${VaultPersistenceStore.DEFAULT_FILE_NAME}.tmp")
        assertTrue(targetFile.exists())
        assertFalse(tmpFile.exists())

        val restored = store.load()
        assertNotNull(restored)
        assertEquals(VaultPresentationMode.FLOATING_WINDOWS, restored!!.presentationMode)
        assertEquals(2, restored.activeSlotIndex)
        assertEquals(1_765_000_123_456L, restored.savedAtMs)
        assertEquals(0.12f, restored.vaultPose.pos.x, 1e-4f)
        assertEquals(1.22f, restored.vaultPose.pos.y, 1e-4f)
        assertEquals(-1.08f, restored.vaultPose.pos.z, 1e-4f)
        assertEquals(0.087f, restored.vaultPose.rot.y, 1e-4f)
        assertEquals("anchor-vault-main", restored.vaultPose.anchorUuid)

        assertEquals(18, restored.slabs.size)
        val slab2 = restored.slabs[2]
        assertTrue(slab2.isPulledOut)
        assertEquals("NVDA", slab2.symbol)
        assertEquals("anchor-slab-2", slab2.anchorUuid)
        assertNotNull(slab2.customPos)
        assertEquals(1.48f, slab2.customPos!!.y, 1e-4f)
        assertFalse(restored.slabs[1].isPulledOut)
        assertNull(restored.slabs[1].customPos)
    }

    @Test
    fun returnsNullCleanlyOnMissingOrCorruptPersistenceFiles() {
        val missing = File(tempFolder.root, "does_not_exist.json")
        assertNull(VaultPersistenceStore.load(missing))

        val corrupt = tempFolder.newFile("corrupt_vault.json")
        corrupt.writeText("{not valid json")
        assertNull(VaultPersistenceStore.load(corrupt))
    }

    @Test
    fun coldRestartTradingStoreRestoresPersistedModeVaultAndSlab6DoFPoses() {
        val dir = tempFolder.newFolder("cold_restart")
        val persistence = VaultPersistenceStore.forDirectory(dir)

        val session1 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261213L, warmupFrames = 6),
            persistence = persistence,
        )
        session1.dispatch(TradingAction.SetPresentationMode(VaultPresentationMode.LEVITATING_HALO))
        session1.dispatch(TradingAction.PullOutSlab(slotIndex = 14)) // 00700.HK
        session1.dispatch(
            TradingAction.UpdateSlabPose(
                slotIndex = 14,
                pos = Vec3(0.35f, 1.56f, -0.94f),
                rot = Quat4(0f, -0.15f, 0f, 0.988f),
                anchorUuid = "slab-14-uuid",
            ),
        )
        session1.dispatch(
            TradingAction.UpdateVaultPose(
                pos = Vec3(-0.10f, 1.38f, -1.12f),
                rot = Quat4(0f, 0.05f, 0f, 0.998f),
                anchorUuid = "vault-uuid",
            ),
        )

        // Simulate cold restart with brand new TradingStore reading same persistence file
        val session2 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261213L, warmupFrames = 6),
            persistence = persistence,
        )
        val restored = session2.state.value
        assertEquals(VaultPresentationMode.LEVITATING_HALO, restored.presentationMode)
        assertEquals(-0.10f, restored.vaultPose.pos.x, 1e-4f)
        assertEquals(1.38f, restored.vaultPose.pos.y, 1e-4f)
        assertEquals("vault-uuid", restored.vaultPose.anchorUuid)

        val slot14 = restored.vaultSlots[14]
        assertTrue(slot14.isPulledOut)
        assertEquals("00700.HK", slot14.symbol)
        assertEquals(0.35f, slot14.customPos!!.x, 1e-4f)
        assertEquals("slab-14-uuid", slot14.anchorUuid)
    }

    @Test
    fun artThemeJsonRoundTripColdRestartAndLegacyFallback() {
        val dir = tempFolder.newFolder("art_theme_persist")
        val persistence = VaultPersistenceStore.forDirectory(dir)

        // 1. Direct snapshot round-trip for CRYSTAL_STRATUM
        val snap = PersistedVaultSnapshot(
            version = PersistedVaultSnapshot.SCHEMA_VERSION,
            presentationMode = VaultPresentationMode.DESK_SCULPTURE,
            artTheme = SpatialArtTheme.CRYSTAL_STRATUM,
            activeSlotIndex = 0,
            vaultPose = VaultWorldPose(pos = Vec3(0f, 1.31f, -1.08f), rot = Quat4()),
            slabs = emptyList(),
            savedAtMs = 1_765_000_999_000L,
        )
        assertTrue(persistence.save(snap))
        val loadedSnap = persistence.load()
        assertNotNull(loadedSnap)
        assertEquals(SpatialArtTheme.CRYSTAL_STRATUM, loadedSnap!!.artTheme)

        // 2. Backwards compatibility: legacy V6 JSON without "artTheme" defaults to TITANIUM_VAULT
        val legacyFile = File(dir, VaultPersistenceStore.DEFAULT_FILE_NAME)
        legacyFile.writeText(
            """{"version":1,"presentationMode":"DESK_SCULPTURE","activeSlotIndex":0,"savedAtMs":100,"vaultPose":{"pos":{"x":0.0,"y":1.31,"z":-1.08},"rot":{"x":0.0,"y":0.0,"z":0.0,"w":1.0},"anchorUuid":null},"slabs":[]}""",
        )
        val legacyLoaded = persistence.load()
        assertNotNull(legacyLoaded)
        assertEquals(SpatialArtTheme.TITANIUM_VAULT, legacyLoaded!!.artTheme)

        // 3. Cold-restart TradingStore persists and restores MARKET_ASTROLABE
        val session1 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261214L, warmupFrames = 6),
            persistence = persistence,
        )
        session1.dispatch(TradingAction.SetArtTheme(SpatialArtTheme.MARKET_ASTROLABE))
        assertEquals(SpatialArtTheme.MARKET_ASTROLABE, session1.state.value.artTheme)

        val session2 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261214L, warmupFrames = 6),
            persistence = persistence,
        )
        assertEquals(SpatialArtTheme.MARKET_ASTROLABE, session2.state.value.artTheme)
    }

    @Test
    fun sculptureModeJsonRoundTripColdRestartAndLegacyFallback() {
        val dir = tempFolder.newFolder("sculpture_mode_persist")
        val persistence = VaultPersistenceStore.forDirectory(dir)

        // 1. Direct snapshot round-trip for HELICAL_TOWER
        val snap = PersistedVaultSnapshot(
            version = PersistedVaultSnapshot.SCHEMA_VERSION,
            presentationMode = VaultPresentationMode.DESK_SCULPTURE,
            sculptureMode = SculptureMode.HELICAL_TOWER,
            activeSlotIndex = 0,
            vaultPose = VaultWorldPose(pos = Vec3(0f, 1.31f, -1.06f), rot = Quat4()),
            slabs = emptyList(),
            savedAtMs = 1_765_001_234_000L,
        )
        assertTrue(persistence.save(snap))
        val loadedSnap = persistence.load()
        assertNotNull(loadedSnap)
        assertEquals(SculptureMode.HELICAL_TOWER, loadedSnap!!.sculptureMode)

        // 2. Backwards compatibility: legacy JSON without "sculptureMode" defaults to CANYON_RIVER
        val legacyFile = File(dir, VaultPersistenceStore.DEFAULT_FILE_NAME)
        legacyFile.writeText(
            """{"version":1,"presentationMode":"DESK_SCULPTURE","artTheme":"TITANIUM_VAULT","activeSlotIndex":0,"savedAtMs":200,"vaultPose":{"pos":{"x":0.0,"y":1.31,"z":-1.06},"rot":{"x":0.0,"y":0.0,"z":0.0,"w":1.0},"anchorUuid":null},"slabs":[]}""",
        )
        val legacyLoaded = persistence.load()
        assertNotNull(legacyLoaded)
        assertEquals(SculptureMode.CANYON_RIVER, legacyLoaded!!.sculptureMode)

        // 3. Cold-restart TradingStore persists and restores HELICAL_TOWER
        val session1 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261215L, warmupFrames = 6),
            persistence = persistence,
        )
        session1.dispatch(TradingAction.SetSculptureMode(SculptureMode.HELICAL_TOWER))
        assertEquals(SculptureMode.HELICAL_TOWER, session1.state.value.sculptureMode)

        val session2 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261215L, warmupFrames = 6),
            persistence = persistence,
        )
        assertEquals(SculptureMode.HELICAL_TOWER, session2.state.value.sculptureMode)
    }

    @Test
    fun highTechModeJsonRoundTripColdRestartAndLegacyFallback() {
        val dir = tempFolder.newFolder("hightech_mode_persist")
        val persistence = VaultPersistenceStore.forDirectory(dir)

        // 1. Direct snapshot round-trip for TICKER_DESK
        val snap = PersistedVaultSnapshot(
            version = PersistedVaultSnapshot.SCHEMA_VERSION,
            presentationMode = VaultPresentationMode.DESK_SCULPTURE,
            highTechMode = HighTechMode.TICKER_DESK,
            activeSlotIndex = 0,
            vaultPose = VaultWorldPose(pos = Vec3(0f, 1.36f, -1.08f), rot = Quat4()),
            slabs = emptyList(),
            savedAtMs = 1_765_002_345_000L,
        )
        assertTrue(persistence.save(snap))
        val loadedSnap = persistence.load()
        assertNotNull(loadedSnap)
        assertEquals(HighTechMode.TICKER_DESK, loadedSnap!!.highTechMode)

        // 2. Backwards compatibility: legacy JSON without "highTechMode" defaults to NYSE_1994_HALL
        val legacyFile = File(dir, VaultPersistenceStore.DEFAULT_FILE_NAME)
        legacyFile.writeText(
            """{"version":1,"presentationMode":"DESK_SCULPTURE","artTheme":"TITANIUM_VAULT","sculptureMode":"CANYON_RIVER","activeSlotIndex":0,"savedAtMs":300,"vaultPose":{"pos":{"x":0.0,"y":1.36,"z":-1.08},"rot":{"x":0.0,"y":0.0,"z":0.0,"w":1.0},"anchorUuid":null},"slabs":[]}""",
        )
        val legacyLoaded = persistence.load()
        assertNotNull(legacyLoaded)
        assertEquals(HighTechMode.NYSE_1994_HALL, legacyLoaded!!.highTechMode)

        // 2b. Legacy V9 mode name "VOLUMETRIC_CONSOLE" migrates to TICKER_DESK
        legacyFile.writeText(
            """{"version":1,"presentationMode":"DESK_SCULPTURE","highTechMode":"VOLUMETRIC_CONSOLE","activeSlotIndex":0,"savedAtMs":301,"vaultPose":{"pos":{"x":0.0,"y":1.36,"z":-1.08},"rot":{"x":0.0,"y":0.0,"z":0.0,"w":1.0},"anchorUuid":null},"slabs":[]}""",
        )
        assertEquals(HighTechMode.TICKER_DESK, persistence.load()!!.highTechMode)

        // 3. Cold-restart TradingStore persists and restores BIG_BOARD_GALLERY
        val session1 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261216L, warmupFrames = 6),
            persistence = persistence,
        )
        session1.dispatch(TradingAction.SetHighTechMode(HighTechMode.BIG_BOARD_GALLERY))
        assertEquals(HighTechMode.BIG_BOARD_GALLERY, session1.state.value.highTechMode)

        val session2 = TradingStore(
            simulator = MarketSimulatorEngine(seed = 20261216L, warmupFrames = 6),
            persistence = persistence,
        )
        assertEquals(HighTechMode.BIG_BOARD_GALLERY, session2.state.value.highTechMode)
    }
}
