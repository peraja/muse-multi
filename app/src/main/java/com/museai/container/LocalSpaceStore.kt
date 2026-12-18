package com.museai.container

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

/**
 * Local-only Muse Space storage.
 *
 * Group messages live in a JSON file in the app's private storage on this
 * device. There is no Cloudflare Worker, no remote room server, no room
 * token, and no client key: the only network traffic a group turn creates is
 * the tagged accounts' own muse.ai WebViews.
 */
@Immutable
data class SpaceConfig(
    val roomName: String = "",
    val displayName: String = "Anda"
) {
    val normalizedRoom: String
        get() = roomName.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "main" }

    /** Local storage is always ready; kept for call-site compatibility. */
    val isConfigured: Boolean
        get() = true
}

@Immutable
data class SpaceMessage(
    val id: Long,
    val sender: String,
    val role: String,
    val text: String,
    val mentions: List<String> = emptyList(),
    val createdAt: Long = 0L
)

internal class LocalSpaceStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val lock = Any()

    fun loadConfig(): SpaceConfig {
        var roomName = (prefs.getString(KEY_ROOM_NAME, "") ?: "").trim()
        val displayName = (prefs.getString(KEY_DISPLAY_NAME, "Anda") ?: "Anda")
            .trim().ifEmpty { "Anda" }
        if (roomName.isEmpty()) {
            roomName = generatePrivateRoomId()
            return saveConfig(SpaceConfig(roomName = roomName, displayName = displayName))
        }
        return SpaceConfig(roomName = roomName, displayName = displayName)
    }

    fun saveConfig(config: SpaceConfig): SpaceConfig {
        val clean = SpaceConfig(
            roomName = config.normalizedRoom,
            displayName = config.displayName.trim().ifEmpty { "Anda" }
        )
        prefs.edit()
            .putString(KEY_ROOM_NAME, clean.roomName)
            .putString(KEY_DISPLAY_NAME, clean.displayName)
            .apply()
        return clean
    }

    fun createFreshPrivateConfig(currentDisplayName: String): SpaceConfig {
        return saveConfig(
            SpaceConfig(
                roomName = generatePrivateRoomId(),
                displayName = currentDisplayName.ifBlank { "Anda" }
            )
        )
    }

    private fun generatePrivateRoomId(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        val sb = StringBuilder("ms-")
        repeat(10) { sb.append(alphabet[secureRandom.nextInt(alphabet.length)]) }
        return sb.toString()
    }

    suspend fun testHealth(config: SpaceConfig): Result<String> {
        return Result.success("Ruang lokal #${config.normalizedRoom} siap di perangkat ini")
    }

    suspend fun fetchMessages(config: SpaceConfig, afterId: Long = 0L): Result<List<SpaceMessage>> {
        return runCatching {
            synchronized(lock) {
                readMessages(config.normalizedRoom)
                    .filter { it.id > afterId }
                    .takeLast(MAX_MESSAGES)
            }
        }
    }

    suspend fun postMessage(
        config: SpaceConfig,
        sender: String,
        text: String,
        mentions: List<String>,
        role: String = "user"
    ): Result<SpaceMessage> {
        return runCatching {
            synchronized(lock) {
                val room = config.normalizedRoom
                val existing = readMessages(room)
                val message = SpaceMessage(
                    id = (existing.maxOfOrNull { it.id } ?: 0L) + 1L,
                    sender = sender.ifBlank { "Anda" },
                    role = if (role == "agent") "agent" else "user",
                    text = text,
                    mentions = mentions,
                    createdAt = System.currentTimeMillis()
                )
                writeMessages(room, (existing + message).takeLast(MAX_MESSAGES))
                message
            }
        }
    }

    suspend fun deleteMessage(config: SpaceConfig, messageId: Long): Result<Unit> {
        return runCatching {
            synchronized(lock) {
                val room = config.normalizedRoom
                writeMessages(room, readMessages(room).filterNot { it.id == messageId })
            }
        }
    }

    suspend fun clearRoom(config: SpaceConfig): Result<Unit> {
        return runCatching {
            synchronized(lock) {
                roomFile(config.normalizedRoom).delete()
                Unit
            }
        }
    }

    /**
     * Instruction text for an account. Local mode has no server for an agent
     * to poll, so this only explains the group identity; turns are delivered
     * by the app through the account's WebView when it is tagged.
     */
    fun buildAgentInstructionPrompt(config: SpaceConfig, member: RoomMember): String {
        return buildString {
            appendLine("Kamu anggota grup diskusi lokal bernama Muse Space.")
            appendLine("- Namamu di grup: ${member.account.label}")
            appendLine("- Handle mention kamu: @${member.mention}")
            appendLine("- Room lokal: ${config.normalizedRoom}")
            appendLine()
            appendLine("Grup ini tersimpan lokal di perangkat pengguna dan tidak memakai server ruang bersama. Pesan grup akan diteruskan ke chat ini oleh aplikasi Muse Multi saat kamu di-tag. Balas pesan yang diteruskan itu dengan ringkas dan jelas; sebut @handle anggota lain bila perlu estafet.")
        }
    }

    private fun roomFile(room: String): File {
        val dir = File(appContext.filesDir, "muse-space").apply { mkdirs() }
        return File(dir, "$room.json")
    }

    private fun readMessages(room: String): List<SpaceMessage> {
        val file = roomFile(room)
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val mentionsArr = item.optJSONArray("mentions")
                val mentions = buildList {
                    if (mentionsArr != null) {
                        for (j in 0 until mentionsArr.length()) {
                            val m = mentionsArr.optString(j, "").trim()
                            if (m.isNotEmpty()) add(m)
                        }
                    }
                }
                add(
                    SpaceMessage(
                        id = item.optLong("id", 0L),
                        sender = item.optString("sender", "Muse"),
                        role = item.optString("role", "agent"),
                        text = item.optString("text", ""),
                        mentions = mentions,
                        createdAt = item.optLong("createdAt", 0L)
                    )
                )
            }
        }
    }

    private fun writeMessages(room: String, messages: List<SpaceMessage>) {
        val arr = JSONArray()
        messages.forEach { message ->
            arr.put(
                JSONObject().apply {
                    put("id", message.id)
                    put("sender", message.sender)
                    put("role", message.role)
                    put("text", message.text)
                    put("mentions", JSONArray(message.mentions))
                    put("createdAt", message.createdAt)
                }
            )
        }
        val target = roomFile(room)
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(target)) {
            target.writeText(arr.toString())
            tmp.delete()
        }
    }

    companion object {
        private const val PREFS_NAME = "muse_local_space"
        private const val KEY_ROOM_NAME = "room_name"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val MAX_MESSAGES = 500
    }
}
