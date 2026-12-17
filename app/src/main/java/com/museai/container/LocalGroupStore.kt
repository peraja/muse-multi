package com.museai.container

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local-only Group Room persistence. Messages and session logs never leave
 * the device: no server, no room token, no polling.
 */
@Immutable
data class GroupMessage(
    val id: Long,
    val sender: String,
    val role: String,
    val text: String,
    val mentions: List<String> = emptyList(),
    val createdAt: Long = 0L
)

@Immutable
data class GroupSessionLog(
    val atEpochMs: Long,
    val accounts: List<String>,
    val promptChars: Int,
    val replyChars: Int,
    val modeLabel: String,
    val toolsAllowed: Boolean
)

internal class LocalGroupStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, FILE_NAME)

    data class Snapshot(
        val messages: List<GroupMessage>,
        val logs: List<GroupSessionLog>,
        val nextId: Long
    )

    fun load(): Snapshot {
        if (!file.exists()) return Snapshot(emptyList(), emptyList(), 1L)
        return runCatching {
            val root = JSONObject(file.readText())
            val msgArr = root.optJSONArray("messages") ?: JSONArray()
            val messages = buildList {
                for (i in 0 until msgArr.length()) {
                    val o = msgArr.optJSONObject(i) ?: continue
                    val mentions = o.optJSONArray("mentions")?.let { arr ->
                        buildList { for (j in 0 until arr.length()) add(arr.optString(j)) }
                    } ?: emptyList()
                    add(
                        GroupMessage(
                            id = o.optLong("id"),
                            sender = o.optString("sender"),
                            role = o.optString("role"),
                            text = o.optString("text"),
                            mentions = mentions,
                            createdAt = o.optLong("createdAt")
                        )
                    )
                }
            }
            val logArr = root.optJSONArray("logs") ?: JSONArray()
            val logs = buildList {
                for (i in 0 until logArr.length()) {
                    val o = logArr.optJSONObject(i) ?: continue
                    val accounts = o.optJSONArray("accounts")?.let { arr ->
                        buildList { for (j in 0 until arr.length()) add(arr.optString(j)) }
                    } ?: emptyList()
                    add(
                        GroupSessionLog(
                            atEpochMs = o.optLong("at"),
                            accounts = accounts,
                            promptChars = o.optInt("promptChars"),
                            replyChars = o.optInt("replyChars"),
                            modeLabel = o.optString("mode"),
                            toolsAllowed = o.optBoolean("tools")
                        )
                    )
                }
            }
            val nextId = root.optLong("nextId", (messages.maxOfOrNull { it.id } ?: 0L) + 1L)
            Snapshot(messages.takeLast(MAX_MESSAGES), logs.takeLast(MAX_LOGS), nextId.coerceAtLeast(1L))
        }.getOrDefault(Snapshot(emptyList(), emptyList(), 1L))
    }

    fun save(messages: List<GroupMessage>, logs: List<GroupSessionLog>, nextId: Long) {
        runCatching {
            val root = JSONObject()
            root.put("nextId", nextId)
            root.put("messages", JSONArray().apply {
                messages.takeLast(MAX_MESSAGES).forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("sender", m.sender)
                        put("role", m.role)
                        put("text", m.text)
                        put("mentions", JSONArray(m.mentions))
                        put("createdAt", m.createdAt)
                    })
                }
            })
            root.put("logs", JSONArray().apply {
                logs.takeLast(MAX_LOGS).forEach { l ->
                    put(JSONObject().apply {
                        put("at", l.atEpochMs)
                        put("accounts", JSONArray(l.accounts))
                        put("promptChars", l.promptChars)
                        put("replyChars", l.replyChars)
                        put("mode", l.modeLabel)
                        put("tools", l.toolsAllowed)
                    })
                }
            })
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    companion object {
        private const val FILE_NAME = "group_room_local.json"
        private const val MAX_MESSAGES = 200
        private const val MAX_LOGS = 100
    }
}
