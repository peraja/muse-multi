package com.museai.container

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.museai.container.ui.MuseAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal data class RoomMember(
    val account: MuseAccount,
    val mention: String,
    val hasSavedCookie: Boolean
)

internal data class PendingGroupAttachment(
    val id: String,
    val uri: Uri,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long
)

/** Token-saver output caps. Default Chuẩn 400 từ. */
internal enum class GroupOutputMode(val label: String, val maxWords: Int) {
    NHANH("Nhanh", 200),
    CHUAN("Chuẩn", 400),
    SAU("Sâu", 800)
}

/**
 * Group Room LOCAL: phòng, lịch sử và log nằm trên máy, không server.
 * Token-saver mặc định: gọi 1 ghế, không relay tự động, prompt vỏ gọn,
 * không gửi lịch sử phòng, khóa tool trừ khi người dùng bật cho lượt gửi.
 */
internal class GroupRoom(
    context: Context,
    private val scope: CoroutineScope,
    private val webBridge: GroupWebViewBridge? = null,
    private val onAccountTurnFinished: (String) -> Unit = {}
) {
    private val store = LocalGroupStore(context)
    private val snapshot = store.load()
    private val nextId = AtomicLong(snapshot.nextId)

    var members by mutableStateOf<List<RoomMember>>(emptyList())
        private set
    var messages by mutableStateOf(snapshot.messages)
        private set
    var sessionLogs by mutableStateOf(snapshot.logs)
        private set
    var draft by mutableStateOf("")
    var selectedIds by mutableStateOf<Set<String>>(emptySet())
    var pendingAttachments by mutableStateOf<List<PendingGroupAttachment>>(emptyList())
        private set
    var replyingTo by mutableStateOf<GroupMessage?>(null)
        private set

    // Token-saver controls
    var outputMode by mutableStateOf(GroupOutputMode.CHUAN)
    var allowTools by mutableStateOf(false)
    /** Tóm tắt Boss cho vòng phản biện (≤800 ký tự), thay cho lịch sử phòng. */
    var bossSummary by mutableStateOf("")
    var useBossSummary by mutableStateOf(false)

    var isSending by mutableStateOf(false)
        private set
    var dispatchStatus by mutableStateOf<String?>(null)
        private set
    var activeDispatchAccountIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    private val activeDispatchJobs = CopyOnWriteArrayList<Job>()
    private val accountMutexes = ConcurrentHashMap<String, Mutex>()
    private val activeTurnCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val statusByAccount = ConcurrentHashMap<String, String>()
    private val suppressUnreadUntilMs = ConcurrentHashMap<String, Long>()
    private val dispatchSemaphore = Semaphore(MAX_PARALLEL_DISPATCH)

    val totalLoggedTurns: Int get() = sessionLogs.sumOf { it.accounts.size }

    fun isDispatchingAccount(accountId: String): Boolean = accountId in activeDispatchAccountIds

    fun markUnreadSuppressed(accountId: String, durationMs: Long = 5_000L) {
        val targetUntil = SystemClock.elapsedRealtime() + durationMs
        suppressUnreadUntilMs.compute(accountId) { _, existing ->
            if (existing != null && existing > targetUntil) existing else targetUntil
        }
    }

    fun shouldSuppressUnread(accountId: String): Boolean {
        if (accountId in activeDispatchAccountIds) return true
        val until = suppressUnreadUntilMs[accountId] ?: return false
        if (SystemClock.elapsedRealtime() <= until) return true
        suppressUnreadUntilMs.remove(accountId, until)
        return false
    }

    fun syncAccounts(accounts: List<MuseAccount>, cookieAccountIds: Set<String>) {
        val roster = buildRoomMembers(accounts, cookieAccountIds)
        members = roster
        val validIds = roster.map { it.account.id }.toSet()
        selectedIds = selectedIds.intersect(validIds)
    }

    fun cancelDispatch() {
        activeDispatchJobs.forEach { it.cancel() }
        activeDispatchJobs.clear()
        activeTurnCounts.clear()
        statusByAccount.clear()
        dispatchStatus = null
        activeDispatchAccountIds = emptySet()
    }

    fun toggleMember(accountId: String) {
        selectedIds = if (accountId in selectedIds) selectedIds - accountId else selectedIds + accountId
    }

    fun insertMention(member: RoomMember) {
        selectedIds = selectedIds + member.account.id
        val current = draft
        draft = if (ACTIVE_MENTION_QUERY.containsMatchIn(current)) {
            ACTIVE_MENTION_QUERY.replace(current) { match ->
                "${match.groupValues[1]}@${member.mention} "
            }
        } else {
            val sep = if (current.isEmpty() || current.endsWith(" ")) "" else " "
            "$current$sep@${member.mention} "
        }
    }

    fun removeSelectedMember(member: RoomMember) {
        selectedIds = selectedIds - member.account.id
        val tokenRegex = Regex("(?i)(?:^|\\s)@${Regex.escape(member.mention)}(?=\\s|$)")
        draft = tokenRegex.replace(draft, " ").replace(Regex("\\s{2,}"), " ").trimStart()
    }

    fun activeMentionQuery(): String? {
        val match = ACTIVE_MENTION_QUERY.find(draft) ?: return null
        return match.groupValues[2]
    }

    fun dismissMentionQuery() {
        draft = ACTIVE_MENTION_QUERY.replace(draft, "").trimEnd()
    }

    fun resolvedSelectedMembers(): List<RoomMember> {
        val mentionedIds = extractMentionedMembers(draft, members, excludeAccountId = null)
            .map { it.account.id }.toSet()
        return members.filter { it.account.id in selectedIds || it.account.id in mentionedIds }
    }

    /** Mục tiêu gửi thật: ghế đã chọn, hoặc mặc định đúng 1 ghế đầu tiên đã đăng nhập. */
    fun dispatchTargets(): List<RoomMember> {
        val explicit = resolvedSelectedMembers()
        if (explicit.isNotEmpty()) return explicit
        return members.filter { it.hasSavedCookie }.take(1).ifEmpty { members.take(1) }
    }

    fun hasMessageBodyText(): Boolean {
        var stripped = ROOM_MENTION.replace(draft, " ")
        members.forEach { member ->
            if (member.account.label.isNotBlank()) {
                val labelRe = Regex(
                    "(?<![\\p{L}\\p{N}_@])@${Regex.escape(member.account.label.trim())}(?![\\p{L}\\p{N}_])",
                    RegexOption.IGNORE_CASE
                )
                stripped = labelRe.replace(stripped, " ")
            }
        }
        return stripped.trim().isNotEmpty()
    }

    fun addAttachments(context: Context, uris: List<Uri>): String? {
        if (uris.isEmpty()) return null
        val current = pendingAttachments.toMutableList()
        var warning: String? = null
        val resolver = context.contentResolver
        for (uri in uris) {
            if (current.size >= MAX_GROUP_ATTACHMENTS) {
                warning = "Tối đa $MAX_GROUP_ATTACHMENTS file đính kèm mỗi tin."
                break
            }
            if (current.any { it.uri == uri }) continue
            var name = "file_${System.currentTimeMillis()}"
            var size = -1L
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                        }
                    }
            }
            if (size > MAX_ATTACHMENT_BYTES) {
                warning = "File tối đa 6 MB ($name quá lớn)."
                continue
            }
            val mime = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            current.add(
                PendingGroupAttachment(
                    id = "${SystemClock.elapsedRealtimeNanos()}_${current.size}",
                    uri = uri,
                    fileName = name,
                    mimeType = mime,
                    sizeBytes = size.coerceAtLeast(0L)
                )
            )
        }
        pendingAttachments = current
        return warning
    }

    fun removeAttachment(id: String) {
        pendingAttachments = pendingAttachments.filterNot { it.id == id }
    }

    fun startReplyTo(message: GroupMessage): RoomMember? {
        replyingTo = message
        val matched = findMemberForMessage(message)
        if (matched != null) selectedIds = selectedIds + matched.account.id
        return matched
    }

    fun tagMemberOnlyFromMessage(message: GroupMessage): RoomMember? {
        replyingTo = null
        val matched = findMemberForMessage(message)
        if (matched != null) {
            selectedIds = selectedIds + matched.account.id
            if (!draft.contains("@${matched.mention}", ignoreCase = true)) {
                val sep = if (draft.isEmpty() || draft.endsWith(" ")) "" else " "
                draft = "$draft$sep@${matched.mention} "
            }
            return matched
        }
        if (activeMentionQuery() == null) {
            val sep = if (draft.isEmpty() || draft.endsWith(" ")) "" else " "
            draft = "$draft$sep@"
        }
        return null
    }

    private fun findMemberForMessage(message: GroupMessage): RoomMember? {
        if (message.role == "agent") {
            return members.firstOrNull {
                it.account.label.equals(message.sender, ignoreCase = true) ||
                    it.mention.equals(message.sender, ignoreCase = true)
            }
        }
        val firstMention = message.mentions.firstOrNull()
        if (!firstMention.isNullOrBlank()) {
            return members.firstOrNull { it.mention.equals(firstMention, ignoreCase = true) }
        }
        return null
    }

    fun deleteMessage(message: GroupMessage) {
        if (replyingTo?.id == message.id) replyingTo = null
        messages = messages.filterNot { it.id == message.id }
        persist()
    }

    fun resendMessageToAgents(message: GroupMessage) {
        if (webBridge == null) return
        val mentioned = if (message.mentions.isNotEmpty()) {
            val lowerSet = message.mentions.map { compactMentionKey(it) }.toSet()
            members.filter {
                compactMentionKey(it.mention) in lowerSet ||
                    compactMentionKey(it.account.label) in lowerSet
            }
        } else {
            extractMentionedMembers(message.text, members, excludeAccountId = null)
        }
        // Tiết kiệm token: gửi lại chỉ tới ghế được tag, không tag thì 1 ghế.
        val targets = mentioned.ifEmpty {
            members.filter { it.hasSavedCookie }.take(1).ifEmpty { members.take(1) }
        }
        if (targets.isEmpty()) return
        errorMessage = null
        launchDispatch(targets, message.text, replyTo = null, attachments = emptyList())
    }

    fun clearReplyTarget() {
        replyingTo = null
    }

    fun clearHistory() {
        if (isSending) return
        cancelDispatch()
        replyingTo = null
        messages = emptyList()
        errorMessage = null
        persist()
    }

    fun invalidate(accountId: String) {
        if (accountId in activeDispatchAccountIds) {
            activeDispatchAccountIds = activeDispatchAccountIds - accountId
            if (activeDispatchAccountIds.isEmpty()) cancelDispatch()
        }
        members = members.filterNot { it.account.id == accountId }
        selectedIds = selectedIds - accountId
    }

    /**
     * Gửi tin. Nếu đích >1 ghế mà [confirmedMulti] chưa bật, trả về
     * [CONFIRM_MULTI] để UI hiện hộp xác nhận "phiên này = N lượt".
     */
    fun send(context: Context, confirmedMulti: Boolean = false): String? {
        if (isSending) return "Đang gửi..."
        val rawInput = draft.trim()
        val attachedItems = pendingAttachments.toList()
        if (rawInput.isEmpty() && attachedItems.isEmpty()) {
            return "Viết tin nhắn hoặc đính kèm file trước."
        }
        val targets = dispatchTargets()
        if (targets.isEmpty()) return "Chưa có tài khoản nào. Thêm tài khoản trước."
        if (targets.size > 1 && !confirmedMulti) return CONFIRM_MULTI

        val replyTarget = replyingTo
        val effectiveInput = rawInput.ifEmpty {
            if (attachedItems.size == 1) "Xem file đính kèm này." else "Xem ${attachedItems.size} file đính kèm này."
        }
        val attachmentLines = attachedItems.joinToString("\n") { item ->
            val sizeLabel = formatAttachmentSize(item.sizeBytes)
            if (sizeLabel.isNotEmpty()) "📎 ${item.fileName} ($sizeLabel)" else "📎 ${item.fileName}"
        }
        val displayBody = if (attachmentLines.isNotEmpty()) "$effectiveInput\n$attachmentLines" else effectiveInput
        val formattedText = if (replyTarget != null) {
            val snippet = replyTarget.text.replace('\n', ' ').trim().take(90)
            "↩ ${replyTarget.sender}: \"$snippet\"\n$displayBody"
        } else {
            displayBody
        }

        isSending = true
        errorMessage = null
        draft = ""
        selectedIds = emptySet()
        pendingAttachments = emptyList()
        replyingTo = null
        val appContext = context.applicationContext

        scope.launch {
            val payloads: List<LocalAttachmentPayload> = if (attachedItems.isNotEmpty()) {
                withContext(Dispatchers.IO) { readAttachmentPayloads(appContext, attachedItems) }
            } else {
                emptyList()
            }
            isSending = false
            if (attachedItems.isNotEmpty() && payloads.isEmpty()) {
                draft = rawInput
                pendingAttachments = attachedItems
                replyingTo = replyTarget
                errorMessage = "Không đọc được file đính kèm (tối đa 6 MB)."
                return@launch
            }
            appendMessage(
                GroupMessage(
                    id = nextId.getAndIncrement(),
                    sender = "Phúc",
                    role = "user",
                    text = formattedText,
                    mentions = targets.map { it.mention },
                    createdAt = System.currentTimeMillis()
                )
            )
            if (webBridge != null) {
                launchDispatch(targets, effectiveInput, replyTarget, payloads)
            }
        }
        return null
    }

    private fun appendMessage(message: GroupMessage) {
        messages = (messages + message).takeLast(200)
        persist()
    }

    private fun persist() {
        val msgs = messages
        val logs = sessionLogs
        val next = nextId.get()
        scope.launch(Dispatchers.IO) { store.save(msgs, logs, next) }
    }

    /** Prompt vỏ gọn (<300 ký tự ngoài đề/tóm tắt): vai + đề + trần từ + khóa tool. */
    private fun buildPrompt(member: RoomMember, taskText: String, replyTo: GroupMessage?): String {
        val summary = if (useBossSummary) bossSummary.trim().take(800) else ""
        return buildString {
            append("[Council][${member.account.label}] ")
            if (summary.isNotEmpty()) append("Tóm tắt Boss: $summary\n")
            if (replyTo != null && summary.isEmpty()) {
                append("Bối cảnh: ${replyTo.sender}: ${replyTo.text.replace('\n', ' ').trim().take(240)}\n")
            }
            append("Đề: $taskText\n")
            append("Trả lời ≤${outputMode.maxWords} từ: Verdict / ý chính / rủi ro. Không lặp đề, không kể quy trình. ")
            append(
                if (allowTools) "Được dùng tool khi thật cần."
                else "Chỉ phân tích trên đề, không browse/file/tool."
            )
        }
    }

    private fun publishAggregateStatus() {
        val activeIds = activeTurnCounts.entries
            .filter { it.value.get() > 0 }
            .map { it.key }
            .toSet()
        activeDispatchAccountIds = activeIds
        val activeMembers = members.filter { it.account.id in activeIds }
        dispatchStatus = when (activeMembers.size) {
            0 -> null
            1 -> statusByAccount[activeMembers.first().account.id]
                ?: "${activeMembers.first().account.label} đang trả lời..."
            else -> "Đang chạy (${activeMembers.size} ghế): " +
                activeMembers.joinToString(", ") { it.account.label }
        }
    }

    private fun launchDispatch(
        targets: List<RoomMember>,
        taskText: String,
        replyTo: GroupMessage?,
        attachments: List<LocalAttachmentPayload>
    ) {
        val bridge = webBridge ?: return
        val modeAtSend = outputMode
        val toolsAtSend = allowTools
        val job = scope.launch {
            val failures: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())
            val ready = targets.filter { member ->
                if (!member.hasSavedCookie) {
                    failures.add("${member.account.label} chưa đăng nhập muse.ai")
                    false
                } else {
                    true
                }
            }
            if (ready.isEmpty()) {
                if (failures.isNotEmpty()) errorMessage = failures.distinct().joinToString(" | ")
                return@launch
            }
            ready.forEach { member ->
                activeTurnCounts.computeIfAbsent(member.account.id) { AtomicInteger(0) }.incrementAndGet()
                statusByAccount[member.account.id] = "Đang gọi ${member.account.label}..."
            }
            publishAggregateStatus()

            val promptCharsTotal = AtomicInteger(0)
            val replyCharsTotal = AtomicInteger(0)
            try {
                coroutineScope {
                    val jobs = ready.map { member ->
                        async(Dispatchers.Default) {
                            dispatchToMember(
                                member = member,
                                bridge = bridge,
                                taskText = taskText,
                                replyTo = replyTo,
                                attachments = attachments,
                                failures = failures,
                                promptCharsTotal = promptCharsTotal,
                                replyCharsTotal = replyCharsTotal
                            )
                        }
                    }
                    jobs.awaitAll()
                }
            } finally {
                publishAggregateStatus()
            }

            sessionLogs = (sessionLogs + GroupSessionLog(
                atEpochMs = System.currentTimeMillis(),
                accounts = ready.map { it.account.label },
                promptChars = promptCharsTotal.get(),
                replyChars = replyCharsTotal.get(),
                modeLabel = modeAtSend.label,
                toolsAllowed = toolsAtSend
            )).takeLast(100)
            persist()
            if (failures.isNotEmpty()) {
                errorMessage = failures.distinct().joinToString(" | ")
            }
        }
        activeDispatchJobs.add(job)
        job.invokeOnCompletion { activeDispatchJobs.remove(job) }
    }


    /** Một lượt gọi một ghế; tách riêng để tránh lambda lồng sâu (FIR StackOverflow). */
    private suspend fun dispatchToMember(
        member: RoomMember,
        bridge: GroupWebViewBridge,
        taskText: String,
        replyTo: GroupMessage?,
        attachments: List<LocalAttachmentPayload>,
        failures: MutableList<String>,
        promptCharsTotal: AtomicInteger,
        replyCharsTotal: AtomicInteger
    ) {
        val prompt = buildPrompt(member, taskText, replyTo)
        promptCharsTotal.addAndGet(prompt.length)
        val mutex = accountMutexes.computeIfAbsent(member.account.id) { Mutex() }
        try {
            val result: Result<String> = dispatchSemaphore.withPermit {
                mutex.withLock {
                    bridge.dispatchTurn(
                        member = member,
                        prompt = prompt,
                        markerText = taskText,
                        attachments = attachments,
                        onProgress = { status: String ->
                            statusByAccount[member.account.id] = status
                            scope.launch(Dispatchers.Main) { publishAggregateStatus() }
                        }
                    )
                }
            }
            withContext(Dispatchers.Main) {
                val replyText = result.getOrNull()
                if (replyText != null) {
                    replyCharsTotal.addAndGet(replyText.length)
                    // Không relay: @mention trong câu trả lời không tự gọi ghế khác.
                    appendMessage(
                        GroupMessage(
                            id = nextId.getAndIncrement(),
                            sender = member.account.label,
                            role = "agent",
                            text = replyText,
                            mentions = emptyList(),
                            createdAt = System.currentTimeMillis()
                        )
                    )
                } else {
                    val err = result.exceptionOrNull()
                    if (err is CancellationException) throw err
                    failures.add(err?.localizedMessage ?: "${member.account.label} không trả lời được")
                }
            }
        } finally {
            markUnreadSuppressed(member.account.id, 5_000L)
            withContext(Dispatchers.Main) {
                onAccountTurnFinished(member.account.id)
                val remaining = activeTurnCounts[member.account.id]?.decrementAndGet() ?: 0
                if (remaining <= 0) {
                    activeTurnCounts.remove(member.account.id)
                    statusByAccount.remove(member.account.id)
                }
                publishAggregateStatus()
            }
        }
    }

    companion object {
        const val CONFIRM_MULTI = "__CONFIRM_MULTI__"
        private const val MAX_PARALLEL_DISPATCH = 2
    }
}

private const val MAX_GROUP_ATTACHMENTS = 3
private const val MAX_ATTACHMENT_BYTES = 6L * 1024L * 1024L
private val ROOM_MENTION = Regex("(?<![\\p{L}\\p{N}_@])@([a-zA-Z0-9_-]+)")
private val ACTIVE_MENTION_QUERY = Regex("(^|\\s)@([a-zA-Z0-9_-]*)$")

private fun readAttachmentPayloads(
    context: Context,
    items: List<PendingGroupAttachment>
): List<LocalAttachmentPayload> {
    val resolver = context.contentResolver
    return items.mapNotNull { item ->
        runCatching {
            val bytes = resolver.openInputStream(item.uri)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_ATTACHMENT_BYTES) return@use null
                    buf.write(chunk, 0, read)
                }
                buf.toByteArray()
            } ?: return@mapNotNull null
            if (bytes.isEmpty()) return@mapNotNull null
            LocalAttachmentPayload(
                fileName = item.fileName,
                mimeType = item.mimeType,
                base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP)
            )
        }.getOrNull()
    }
}

internal fun formatAttachmentSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    return if (kb >= 1024.0) {
        String.format(Locale.US, "%.1f MB", kb / 1024.0)
    } else {
        "${kb.toInt().coerceAtLeast(1)} KB"
    }
}

private fun compactMentionKey(raw: String): String =
    raw.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "")

private fun extractMentionedMembers(
    text: String,
    roster: List<RoomMember>,
    excludeAccountId: String?
): List<RoomMember> {
    if (text.isBlank() || roster.isEmpty()) return emptyList()
    val handleKeys = ROOM_MENTION.findAll(text)
        .map { compactMentionKey(it.groupValues[1]) }
        .filter { it.isNotEmpty() }
        .toSet()
    return roster.filter { candidate ->
        if (excludeAccountId != null && candidate.account.id == excludeAccountId) return@filter false
        val mentionKey = compactMentionKey(candidate.mention)
        val labelKey = compactMentionKey(candidate.account.label)
        if (mentionKey in handleKeys || (labelKey.isNotEmpty() && labelKey in handleKeys)) return@filter true
        val labelPattern = Regex(
            "(?<![\\p{L}\\p{N}_@])@${Regex.escape(candidate.account.label.trim())}(?![\\p{L}\\p{N}_])",
            RegexOption.IGNORE_CASE
        )
        candidate.account.label.isNotBlank() && labelPattern.containsMatchIn(text)
    }
}

private fun buildRoomMembers(
    accounts: List<MuseAccount>,
    cookieAccountIds: Set<String>
): List<RoomMember> {
    val used = mutableSetOf<String>()
    return accounts.map { account ->
        val base = account.label.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "muse" }
        var mention = base
        var suffix = 2
        while (!used.add(mention)) mention = "$base-${suffix++}"
        RoomMember(
            account = account,
            mention = mention,
            hasSavedCookie = account.id in cookieAccountIds
        )
    }
}
