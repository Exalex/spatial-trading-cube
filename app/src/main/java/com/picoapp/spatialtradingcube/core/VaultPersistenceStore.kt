package com.picoapp.spatialtradingcube.core

import com.picoapp.spatialtradingcube.contract.HighTechMode
import com.picoapp.spatialtradingcube.contract.Quat4
import com.picoapp.spatialtradingcube.contract.SculptureMode
import com.picoapp.spatialtradingcube.contract.SpatialArtTheme
import com.picoapp.spatialtradingcube.contract.TradingUiState
import com.picoapp.spatialtradingcube.contract.VaultPresentationMode
import com.picoapp.spatialtradingcube.contract.VaultWorldPose
import com.picoapp.spatialtradingcube.contract.Vec3
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/** Persisted per-slab pull-out state & 6DoF spatial pose */
data class PersistedSlabPose(
    val slotIndex: Int,
    val symbol: String,
    val isPulledOut: Boolean,
    val customPos: Vec3? = null,
    val customRot: Quat4? = null,
    val anchorUuid: String? = null,
)

/** Complete atomic JSON snapshot for 12-Slot Obsidian Crystal Vault 6DoF persistence */
data class PersistedVaultSnapshot(
    val version: Int = SCHEMA_VERSION,
    val presentationMode: VaultPresentationMode = VaultPresentationMode.DESK_SCULPTURE,
    val activeSlotIndex: Int = 0,
    val vaultPose: VaultWorldPose = VaultWorldPose(),
    val slabs: List<PersistedSlabPose> = emptyList(),
    val savedAtMs: Long = 0L,
    val artTheme: SpatialArtTheme = SpatialArtTheme.TITANIUM_VAULT,
    val sculptureMode: SculptureMode = SculptureMode.CANYON_RIVER,
    val highTechMode: HighTechMode = HighTechMode.NYSE_1994_HALL,
) {
    companion object {
        const val SCHEMA_VERSION: Int = 1
    }
}

/** Persistence abstraction so TradingStore works cleanly in both Android and headless JVM tests */
interface VaultPersistence {
    fun save(snapshot: PersistedVaultSnapshot): Boolean
    fun load(): PersistedVaultSnapshot?
}

/**
 * Layer-1 Atomic File-Backed JSON 6DoF Spatial Persistence Store (pure JVM Kotlin).
 * Writes atomically via `vault_poses.json.tmp` -> atomic replace `vault_poses.json`
 * so sudden app force-stop or power loss never corrupts saved spatial poses.
 */
class VaultPersistenceStore(
    private val file: File,
) : VaultPersistence {

    override fun save(snapshot: PersistedVaultSnapshot): Boolean = save(file, snapshot)

    override fun load(): PersistedVaultSnapshot? = load(file)

    companion object {
        const val DEFAULT_FILE_NAME: String = "vault_poses.json"

        fun forDirectory(dir: File, fileName: String = DEFAULT_FILE_NAME): VaultPersistenceStore =
            VaultPersistenceStore(File(dir, fileName))

        fun fromUiState(
            state: TradingUiState,
            nowMs: Long = System.currentTimeMillis(),
        ): PersistedVaultSnapshot = PersistedVaultSnapshot(
            version = PersistedVaultSnapshot.SCHEMA_VERSION,
            presentationMode = state.presentationMode,
            activeSlotIndex = state.activeSlotIndex,
            vaultPose = state.vaultPose,
            slabs = state.vaultSlots.map { slot ->
                PersistedSlabPose(
                    slotIndex = slot.slotIndex,
                    symbol = slot.symbol,
                    isPulledOut = slot.isPulledOut,
                    customPos = slot.customPos,
                    customRot = slot.customRot,
                    anchorUuid = slot.anchorUuid,
                )
            },
            savedAtMs = nowMs,
            artTheme = state.artTheme,
            sculptureMode = state.sculptureMode,
            highTechMode = state.highTechMode,
        )

        /** Atomic write (`<file>.tmp` -> replace `<file>`). Returns true on success. */
        fun save(file: File, snapshot: PersistedVaultSnapshot): Boolean = runCatching {
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val tmpFile = File(file.parentFile ?: File("."), "${file.name}.tmp")
            val json = serialize(snapshot)
            tmpFile.outputStream().use { out ->
                out.write(json.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                runCatching { out.fd.sync() }
            }

            // Try true atomic move first, then standard replace fallback (handles Windows locks cleanly)
            val moved = runCatching {
                Files.move(
                    tmpFile.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                true
            }.getOrElse {
                runCatching {
                    Files.move(
                        tmpFile.toPath(),
                        file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                    true
                }.getOrElse {
                    if (file.exists()) file.delete()
                    tmpFile.renameTo(file)
                }
            }
            moved
        }.getOrDefault(false)

        fun load(file: File): PersistedVaultSnapshot? = runCatching {
            if (!file.exists() || !file.isFile) return null
            val text = file.readText(StandardCharsets.UTF_8)
            deserialize(text)
        }.getOrNull()

        /** Zero-dependency deterministic JSON serializer */
        fun serialize(snapshot: PersistedVaultSnapshot): String {
            val sb = StringBuilder(1024)
            sb.append("{\n")
            sb.append("  \"version\": ").append(snapshot.version).append(",\n")
            sb.append("  \"presentationMode\": \"").append(snapshot.presentationMode.name).append("\",\n")
            sb.append("  \"artTheme\": \"").append(snapshot.artTheme.name).append("\",\n")
            sb.append("  \"sculptureMode\": \"").append(snapshot.sculptureMode.name).append("\",\n")
            sb.append("  \"highTechMode\": \"").append(snapshot.highTechMode.name).append("\",\n")
            sb.append("  \"activeSlotIndex\": ").append(snapshot.activeSlotIndex).append(",\n")
            sb.append("  \"savedAtMs\": ").append(snapshot.savedAtMs).append(",\n")
            sb.append("  \"vaultPose\": ")
            appendVaultPose(sb, snapshot.vaultPose)
            sb.append(",\n")
            sb.append("  \"slabs\": [\n")
            snapshot.slabs.forEachIndexed { idx, slab ->
                sb.append("    {")
                sb.append("\"slotIndex\":").append(slab.slotIndex).append(",")
                sb.append("\"symbol\":\"").append(escapeJson(slab.symbol)).append("\",")
                sb.append("\"isPulledOut\":").append(slab.isPulledOut).append(",")
                sb.append("\"customPos\":")
                if (slab.customPos != null) appendVec3(sb, slab.customPos) else sb.append("null")
                sb.append(",\"customRot\":")
                if (slab.customRot != null) appendQuat4(sb, slab.customRot) else sb.append("null")
                sb.append(",\"anchorUuid\":")
                if (slab.anchorUuid != null) {
                    sb.append("\"").append(escapeJson(slab.anchorUuid)).append("\"")
                } else {
                    sb.append("null")
                }
                sb.append("}")
                if (idx < snapshot.slabs.lastIndex) sb.append(",")
                sb.append("\n")
            }
            sb.append("  ]\n")
            sb.append("}\n")
            return sb.toString()
        }

        /** Zero-dependency resilient JSON deserializer; returns null on corrupt input */
        fun deserialize(json: String): PersistedVaultSnapshot? = runCatching {
            val trimmed = json.trim()
            if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null

            val version = extractInt(trimmed, "version") ?: PersistedVaultSnapshot.SCHEMA_VERSION
            val modeName = extractString(trimmed, "presentationMode") ?: return null
            val mode = VaultPresentationMode.entries.firstOrNull { it.name == modeName } ?: return null
            val artTheme = extractString(trimmed, "artTheme")?.let { name ->
                SpatialArtTheme.entries.firstOrNull { it.name == name }
            } ?: SpatialArtTheme.TITANIUM_VAULT
            val sculptureMode = extractString(trimmed, "sculptureMode")?.let { name ->
                SculptureMode.entries.firstOrNull { it.name == name }
            } ?: SculptureMode.CANYON_RIVER
            val highTechMode = extractString(trimmed, "highTechMode")?.let { name ->
                when (name) {
                    "OBSIDIAN_SKYLINE" -> HighTechMode.NYSE_1994_HALL
                    "VOLUMETRIC_CONSOLE" -> HighTechMode.TICKER_DESK
                    "HOLOGRAPHIC_OBSERVATORY" -> HighTechMode.BIG_BOARD_GALLERY
                    else -> HighTechMode.entries.firstOrNull { it.name == name }
                }
            } ?: HighTechMode.NYSE_1994_HALL
            val activeSlotIndex = extractInt(trimmed, "activeSlotIndex") ?: 0
            val savedAtMs = extractLong(trimmed, "savedAtMs") ?: 0L

            val vaultPoseBlock = extractObjectBlock(trimmed, "vaultPose") ?: return null
            val vaultPose = parseVaultPose(vaultPoseBlock) ?: return null

            val slabsBlock = extractArrayBlock(trimmed, "slabs")
            val slabs = if (slabsBlock != null) parseSlabsArray(slabsBlock) else emptyList()

            PersistedVaultSnapshot(
                version = version,
                presentationMode = mode,
                activeSlotIndex = activeSlotIndex,
                vaultPose = vaultPose,
                slabs = slabs,
                savedAtMs = savedAtMs,
                artTheme = artTheme,
                sculptureMode = sculptureMode,
                highTechMode = highTechMode,
            )
        }.getOrNull()

        private fun appendVaultPose(sb: StringBuilder, pose: VaultWorldPose) {
            sb.append("{")
            sb.append("\"pos\":")
            appendVec3(sb, pose.pos)
            sb.append(",\"rot\":")
            appendQuat4(sb, pose.rot)
            sb.append(",\"anchorUuid\":")
            if (pose.anchorUuid != null) {
                sb.append("\"").append(escapeJson(pose.anchorUuid)).append("\"")
            } else {
                sb.append("null")
            }
            sb.append("}")
        }

        private fun appendVec3(sb: StringBuilder, v: Vec3) {
            sb.append("{\"x\":").append(fmtFloat(v.x))
                .append(",\"y\":").append(fmtFloat(v.y))
                .append(",\"z\":").append(fmtFloat(v.z))
                .append("}")
        }

        private fun appendQuat4(sb: StringBuilder, q: Quat4) {
            sb.append("{\"x\":").append(fmtFloat(q.x))
                .append(",\"y\":").append(fmtFloat(q.y))
                .append(",\"z\":").append(fmtFloat(q.z))
                .append(",\"w\":").append(fmtFloat(q.w))
                .append("}")
        }

        private fun fmtFloat(value: Float): String {
            val safe = if (value.isFinite()) value else 0f
            return String.format(Locale.US, "%.6f", safe)
        }

        private fun escapeJson(raw: String): String =
            raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")

        private fun unescapeJson(raw: String): String =
            raw.replace("\\\"", "\"").replace("\\n", "\n").replace("\\r", "\r").replace("\\\\", "\\")

        private fun parseVaultPose(block: String): VaultWorldPose? {
            val pos = extractObjectBlock(block, "pos")?.let { parseVec3(it) }
                ?: extractArrayBlock(block, "pos")?.let { parseVec3Array(it) }
                ?: return null
            val rot = extractObjectBlock(block, "rot")?.let { parseQuat4(it) }
                ?: extractArrayBlock(block, "rot")?.let { parseQuat4Array(it) }
                ?: Quat4()
            val anchorUuid = extractNullableString(block, "anchorUuid")
            return VaultWorldPose(pos = pos, rot = rot, anchorUuid = anchorUuid)
        }

        private fun parseSlabsArray(arrayBlock: String): List<PersistedSlabPose> {
            val objects = splitTopLevelObjects(arrayBlock)
            val list = ArrayList<PersistedSlabPose>(objects.size)
            for (obj in objects) {
                val slotIndex = extractInt(obj, "slotIndex") ?: continue
                val symbol = extractString(obj, "symbol") ?: continue
                val isPulledOut = extractBoolean(obj, "isPulledOut") ?: false
                val customPos = extractObjectBlock(obj, "customPos")?.let { parseVec3(it) }
                    ?: extractArrayBlock(obj, "customPos")?.let { parseVec3Array(it) }
                val customRot = extractObjectBlock(obj, "customRot")?.let { parseQuat4(it) }
                    ?: extractArrayBlock(obj, "customRot")?.let { parseQuat4Array(it) }
                val anchorUuid = extractNullableString(obj, "anchorUuid")
                list.add(
                    PersistedSlabPose(
                        slotIndex = slotIndex,
                        symbol = symbol,
                        isPulledOut = isPulledOut,
                        customPos = customPos,
                        customRot = customRot,
                        anchorUuid = anchorUuid,
                    )
                )
            }
            return list
        }

        private fun parseVec3(block: String): Vec3? {
            val x = extractFloat(block, "x") ?: return null
            val y = extractFloat(block, "y") ?: return null
            val z = extractFloat(block, "z") ?: return null
            return Vec3(x = x, y = y, z = z)
        }

        private fun parseVec3Array(arrayBlock: String): Vec3? {
            val nums = Regex("""-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?""")
                .findAll(arrayBlock)
                .mapNotNull { it.value.toFloatOrNull()?.takeIf { f -> f.isFinite() } }
                .toList()
            if (nums.size < 3) return null
            return Vec3(x = nums[0], y = nums[1], z = nums[2])
        }

        private fun parseQuat4(block: String): Quat4? {
            val x = extractFloat(block, "x") ?: return null
            val y = extractFloat(block, "y") ?: return null
            val z = extractFloat(block, "z") ?: return null
            val w = extractFloat(block, "w") ?: return null
            return Quat4(x = x, y = y, z = z, w = w)
        }

        private fun parseQuat4Array(arrayBlock: String): Quat4? {
            val nums = Regex("""-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?""")
                .findAll(arrayBlock)
                .mapNotNull { it.value.toFloatOrNull()?.takeIf { f -> f.isFinite() } }
                .toList()
            if (nums.size < 4) return null
            return Quat4(x = nums[0], y = nums[1], z = nums[2], w = nums[3])
        }

        private fun extractString(json: String, key: String): String? {
            val regex = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""")
            return regex.find(json)?.groupValues?.get(1)?.let { unescapeJson(it) }
        }

        private fun extractNullableString(json: String, key: String): String? {
            val nullRegex = Regex(""""$key"\s*:\s*null\b""")
            if (nullRegex.containsMatchIn(json)) return null
            return extractString(json, key)
        }

        private fun extractInt(json: String, key: String): Int? {
            val regex = Regex(""""$key"\s*:\s*(-?\d+)""")
            return regex.find(json)?.groupValues?.get(1)?.toIntOrNull()
        }

        private fun extractLong(json: String, key: String): Long? {
            val regex = Regex(""""$key"\s*:\s*(-?\d+)""")
            return regex.find(json)?.groupValues?.get(1)?.toLongOrNull()
        }

        private fun extractFloat(json: String, key: String): Float? {
            val regex = Regex(""""$key"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")
            return regex.find(json)?.groupValues?.get(1)?.toFloatOrNull()?.takeIf { it.isFinite() }
        }

        private fun extractBoolean(json: String, key: String): Boolean? {
            val regex = Regex(""""$key"\s*:\s*(true|false)\b""")
            return regex.find(json)?.groupValues?.get(1)?.toBooleanStrictOrNull()
        }

        private fun extractObjectBlock(json: String, key: String): String? {
            val keyRegex = Regex(""""$key"\s*:\s*""")
            val m = keyRegex.find(json) ?: return null
            val start = m.range.last + 1
            if (start >= json.length || json[start] != '{') return null
            return extractBalancedBlock(json, start, '{', '}')
        }

        private fun extractArrayBlock(json: String, key: String): String? {
            val keyRegex = Regex(""""$key"\s*:\s*""")
            val m = keyRegex.find(json) ?: return null
            val start = m.range.last + 1
            if (start >= json.length || json[start] != '[') return null
            return extractBalancedBlock(json, start, '[', ']')
        }

        private fun extractBalancedBlock(json: String, startIndex: Int, openCh: Char, closeCh: Char): String? {
            var depth = 0
            var inString = false
            var escaped = false
            for (i in startIndex until json.length) {
                val c = json[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                    continue
                }
                when (c) {
                    '"' -> inString = true
                    openCh -> depth += 1
                    closeCh -> {
                        depth -= 1
                        if (depth == 0) {
                            return json.substring(startIndex, i + 1)
                        }
                    }
                }
            }
            return null
        }

        private fun splitTopLevelObjects(arrayBlock: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < arrayBlock.length) {
                if (arrayBlock[i] == '{') {
                    val obj = extractBalancedBlock(arrayBlock, i, '{', '}') ?: break
                    out.add(obj)
                    i += obj.length
                } else {
                    i += 1
                }
            }
            return out
        }
    }
}
