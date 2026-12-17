package com.picoapp.spatialtradingcube.scene

import android.os.Looper
import android.util.Log
import com.pico.spatial.core.ecs.AnchorComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.world.WorldTrackingManager
import com.pico.spatial.sense.world.WorldTrackingResult
import com.picoapp.spatialtradingcube.contract.Quat4
import com.picoapp.spatialtradingcube.contract.VaultSlabState
import com.picoapp.spatialtradingcube.contract.VaultWorldPose
import com.picoapp.spatialtradingcube.contract.Vec3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Dual-Layer PICO OS 6 Hardware WorldAnchor Manager for the 12-Slot Obsidian Crystal Vault.
 *
 * - Layer 1 (handled by `VaultPersistenceStore` + `TradingStore`): Atomic JSON 6DoF coordinates
 *   under `context.filesDir` immediately restore vault & slab positions across cold restarts.
 * - Layer 2 (handled here): On real PICO Space Pro headsets with `SPATIAL_DATA` permission,
 *   upgrades the vault and pulled-out slabs with hardware `WorldAnchor` + `AnchorComponent`.
 *   Silently degrades to exact Layer-1 Stage coordinates on Emulator or when permission is unavailable.
 */
class VaultAnchorManager(
    private val onVaultAnchorBound: (anchorUuid: String?) -> Unit,
    private val onSlabAnchorBound: (slotIndex: Int, anchorUuid: String?) -> Unit,
    private val onAnchorTransformUpdated: (anchorUuid: String, worldPos: Vec3) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var updateSubscription: Cancellable? = null

    fun startTrackingUpdates() {
        if (updateSubscription != null) return
        runCatching {
            updateSubscription = WorldTrackingManager.subscribeAnchorUpdate { update ->
                if (update.event == AnchorUpdate.Event.UPDATED) {
                    val pos = update.anchor.transform.position
                    onAnchorTransformUpdated(
                        update.anchor.anchorUUID.toString(),
                        Vec3(pos.x, pos.y, pos.z),
                    )
                }
            }
        }.onFailure { err ->
            Log.i(TAG, "WorldTrackingManager subscription unavailable (emulator fallback): ${err.message}")
        }
    }

    fun restoreAnchors(
        vaultPose: VaultWorldPose,
        slots: List<VaultSlabState>,
        vaultEntityProvider: () -> Entity?,
        slabEntityLookup: (slotIndex: Int) -> Entity?,
    ) {
        val uuidMap = LinkedHashMap<UUID, Int>() // -1 = vault chassis, >= 0 = slab slotIndex
        vaultPose.anchorUuid?.let { raw ->
            runCatching { UUID.fromString(raw) }.getOrNull()?.let { uuidMap[it] = VAULT_ID }
        }
        for (slot in slots) {
            val raw = slot.anchorUuid ?: continue
            runCatching { UUID.fromString(raw) }.getOrNull()?.let { uuidMap[it] = slot.slotIndex }
        }
        if (uuidMap.isEmpty()) return

        scope.launch {
            runCatching {
                when (val res = WorldTrackingManager.loadAnchor(uuidMap.keys.toTypedArray())) {
                    is WorldTrackingResult.Success -> {
                        val loaded = res.data ?: emptyArray()
                        withContext(Dispatchers.Main) {
                            for (anchor in loaded) {
                                val targetIdx = uuidMap[anchor.anchorUUID] ?: continue
                                val entity = if (targetIdx == VAULT_ID) {
                                    vaultEntityProvider()
                                } else {
                                    slabEntityLookup(targetIdx)
                                }
                                if (entity != null) {
                                    bindAnchorComponent(entity, anchor.anchorUUID)
                                }
                            }
                        }
                    }
                    is WorldTrackingResult.Error -> {
                        Log.i(TAG, "Hardware loadAnchor skipped (${res.errorMessage}); JSON pose remains authoritative")
                    }
                }
            }.onFailure { err ->
                Log.i(TAG, "Hardware loadAnchor fallback: ${err.message}")
            }
        }
    }

    fun persistVaultAnchor(
        previousUuid: String?,
        worldPos: Vec3,
        worldQuat: Quat4,
        entityProvider: () -> Entity?,
    ) {
        persistInternal(
            name = "holodesk_vault_chassis",
            previousUuid = previousUuid,
            worldPos = worldPos,
            worldQuat = worldQuat,
            entityProvider = entityProvider,
            onBound = onVaultAnchorBound,
        )
    }

    fun persistSlabAnchor(
        slotIndex: Int,
        previousUuid: String?,
        worldPos: Vec3,
        worldQuat: Quat4,
        entityProvider: () -> Entity?,
    ) {
        persistInternal(
            name = "holodesk_slab_$slotIndex",
            previousUuid = previousUuid,
            worldPos = worldPos,
            worldQuat = worldQuat,
            entityProvider = entityProvider,
            onBound = { uuid -> onSlabAnchorBound(slotIndex, uuid) },
        )
    }

    /**
     * Detaches an entity from its hardware world anchor without creating a new one.
     *
     * Used when the user starts dragging (so the anchor cannot fight the gesture) and when
     * `resetSculptureOffset` / `ResetAllPoses` returns the stage to `(0, 0, 0)`. The
     * `AnchorComponent` is removed on the main thread; the UUID hardware anchor is released
     * on the manager's IO scope. Both operations are failure-tolerant for emulator fallback.
     */
    fun clearAnchor(entity: Entity?, previousUuid: String?) {
        if (entity != null) {
            runCatching {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    entity.components.remove(AnchorComponent::class.java)
                } else {
                    scope.launch {
                        withContext(Dispatchers.Main) {
                            runCatching { entity.components.remove(AnchorComponent::class.java) }
                        }
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to detach AnchorComponent: ${err.message}")
            }
        }

        if (previousUuid.isNullOrBlank()) return
        val uuid = runCatching { UUID.fromString(previousUuid) }.getOrNull() ?: return
        scope.launch {
            runCatching {
                WorldTrackingManager.removeAnchor(uuid)
            }.onFailure { err ->
                Log.i(TAG, "WorldTrackingManager.removeAnchor fallback: ${err.message}")
            }
        }
    }

    fun dispose() {
        runCatching { updateSubscription?.cancel() }
        updateSubscription = null
        scope.cancel()
    }

    private fun persistInternal(
        name: String,
        previousUuid: String?,
        worldPos: Vec3,
        worldQuat: Quat4,
        entityProvider: () -> Entity?,
        onBound: (String?) -> Unit,
    ) {
        scope.launch {
            runCatching {
                if (!previousUuid.isNullOrBlank()) {
                    runCatching { UUID.fromString(previousUuid) }.getOrNull()?.let { old ->
                        WorldTrackingManager.removeAnchor(old)
                    }
                }
                val yawDeg = TradingSceneMath.quatToYawDeg(worldQuat)
                val result = WorldTrackingManager.createAnchor(
                    position = Vector3(worldPos.x, worldPos.y, worldPos.z),
                    rotation = EulerAngles(0f, yawDeg, 0f),
                    name = name,
                )
                when (result) {
                    is WorldTrackingResult.Success -> {
                        val created = result.data
                        if (created != null) {
                            val uuid = created.anchorUUID
                            withContext(Dispatchers.Main) {
                                entityProvider()?.let { bindAnchorComponent(it, uuid) }
                            }
                            onBound(uuid.toString())
                        }
                    }
                    is WorldTrackingResult.Error -> {
                        Log.i(TAG, "createAnchor fallback (${result.errorMessage}); Layer-1 JSON active")
                        if (previousUuid != null) onBound(null)
                    }
                }
            }.onFailure { err ->
                Log.i(TAG, "WorldTrackingManager unavailable: ${err.message}")
            }
        }
    }

    private fun bindAnchorComponent(entity: Entity, uuid: UUID) {
        runCatching {
            val comp = AnchorComponent(
                anchorTarget = AnchorTarget.createWorldAnchorTarget(uuid),
                trackingMode = AnchorComponent.TrackingMode.CONTINUOUS,
            ).apply {
                positionOffset = Vector3.ZERO
            }
            entity.components.set(comp)
        }.onFailure { err ->
            Log.w(TAG, "Failed to attach AnchorComponent for $uuid: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "VaultAnchorManager"
        private const val VAULT_ID = -1
    }
}
