package com.museai.container.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.museai.container.GroupRoom
import com.museai.container.PendingGroupAttachment
import com.museai.container.RoomMember
import com.museai.container.SpaceConfig
import com.museai.container.SpaceMessage
import com.museai.container.formatAttachmentSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun GroupRoomPage(
    room: GroupRoom,
    warmAccountIds: Set<String>,
    onOpenAccount: (MuseAccount) -> Unit,
    onWakeAccount: (MuseAccount) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var localError by remember { mutableStateOf<String?>(null) }
    var draftFieldValue by remember { mutableStateOf(TextFieldValue(room.draft)) }
    val listState = rememberLazyListState()
    val composerFocusRequester = remember { FocusRequester() }

    val coroutineScope = rememberCoroutineScope()
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableStateOf(0) }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var partialTranscript by remember { mutableStateOf("") }

    val attachFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val warning = room.addAttachments(context, uris)
            localError = warning
        }
    }

    fun destroyRecognizer() {
        speechRecognizer?.let { recognizer ->
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }
        speechRecognizer = null
        partialTranscript = ""
    }

    fun cancelVoiceCapture() {
        isRecordingVoice = false
        recordingSeconds = 0
        destroyRecognizer()
    }

    fun finishVoiceCapture(spoken: String) {
        val clean = spoken.trim()
        isRecordingVoice = false
        recordingSeconds = 0
        destroyRecognizer()
        if (clean.isEmpty()) {
            localError = "Suara tidak terdengar jelas, coba ulangi."
            return
        }
        localError = null
        room.appendDictatedText(clean)
        if (room.callMemberIds.isNotEmpty()) {
            // Voice-call turn: send straight to the accounts in the call;
            // their reply is read aloud.
            localError = room.send(context)
        } else {
            runCatching { composerFocusRequester.requestFocus() }
        }
    }

    fun stopAndTranscribeVoice() {
        // Ask the recognizer to finalize; onResults/onError completes the turn.
        runCatching { speechRecognizer?.stopListening() }
            .onFailure { finishVoiceCapture(partialTranscript) }
    }

    fun startVoiceCapture() {
        localError = null
        cancelVoiceCapture()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            localError = "Pengenalan suara tidak tersedia di perangkat ini."
            return
        }
        // Prefer on-device recognition where the platform offers it
        // (Android 12+); older devices use the system recognition service.
        // Either way there is no Cloudflare/Worker transcription endpoint.
        val recognizer = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) partialTranscript = text
            }
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                finishVoiceCapture(text.ifBlank { partialTranscript })
            }
            override fun onError(error: Int) {
                if (partialTranscript.isNotBlank()) {
                    finishVoiceCapture(partialTranscript)
                } else {
                    isRecordingVoice = false
                    recordingSeconds = 0
                    destroyRecognizer()
                    localError = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Izin mikrofon diperlukan untuk merekam suara."
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "Suara tidak terdengar jelas, coba ulangi."
                        else -> "Pengenalan suara gagal (kode $error), coba lagi."
                    }
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        recordingSeconds = 0
        isRecordingVoice = true
        runCatching { recognizer.startListening(intent) }
            .onFailure {
                isRecordingVoice = false
                destroyRecognizer()
                localError = "Tidak dapat memulai pengenalan suara."
            }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            coroutineScope.launch {
                delay(280L)
                startVoiceCapture()
            }
        } else {
            localError = "Izin mikrofon diperlukan untuk merekam suara."
        }
    }

    LaunchedEffect(isRecordingVoice) {
        if (!isRecordingVoice) return@LaunchedEffect
        while (isRecordingVoice) {
            delay(1000L)
            recordingSeconds += 1
            if (recordingSeconds >= 55) {
                stopAndTranscribeVoice()
                break
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cancelVoiceCapture()
        }
    }

    LaunchedEffect(room.draft) {
        if (draftFieldValue.text != room.draft) {
            draftFieldValue = TextFieldValue(
                text = room.draft,
                selection = TextRange(room.draft.length)
            )
        }
    }

    val mentionQuery = room.activeMentionQuery()
    val mentionSuggestions = remember(room.members, mentionQuery) {
        if (mentionQuery == null) {
            emptyList()
        } else {
            val q = mentionQuery.trim().lowercase()
            room.members.filter { member ->
                q.isEmpty() ||
                    member.account.label.lowercase().contains(q) ||
                    member.mention.contains(q)
            }
        }
    }
    val selectedMembers = room.resolvedSelectedMembers()

    DisposableEffect(room.config.normalizedRoom) {
        if (room.config.isConfigured) {
            room.startPolling()
        }
        onDispose {
            room.stopPolling()
        }
    }

    LaunchedEffect(room.messages.size) {
        if (room.messages.isNotEmpty()) {
            listState.animateScrollToItem(room.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 78.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Muse Space",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp),
                    color = MuseColors.TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        tint = if (room.config.isConfigured && room.isConnected) MuseColors.StatusLive else MuseColors.TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = when {
                            !room.config.isConfigured -> "Ruang lokal belum siap"
                            room.isConnected -> "Room #${room.config.normalizedRoom} • Live"
                            else -> "Room #${room.config.normalizedRoom} • Lokal di perangkat"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (room.isConnected) MuseColors.StatusLiveText else MuseColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (room.config.isConfigured) {
                    Surface(
                        onClick = { room.refreshNow() },
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Muat ulang Space",
                                tint = MuseColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (room.messages.isNotEmpty()) {
                    Surface(
                        onClick = { room.clearHistory() },
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Bersihkan pesan room",
                                tint = MuseColors.StatusDanger,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Main content: Setup card OR Live Space messages
        if (!room.config.isConfigured) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Muse Space lokal",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MuseColors.TextPrimary
                        )
                        Text(
                            text = "Semua akun Muse bisa saling baca dan balas di 1 ruang grup bersama yang tersimpan lokal di perangkat ini, tanpa server ruang bersama.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MuseColors.SurfaceSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Langkah cepat:",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MuseColors.TextPrimary
                                )
                                Text(
                                    text = "1. Tag akun yang ingin dibangunkan dengan @nama.\n2. Kirim pesan, atau mulai Call untuk bicara.\n3. Akun yang tidak di-tag tetap tidur untuk menghemat RAM.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary
                                )
                            }
                        }

                        Button(
                            onClick = { room.refreshNow() },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MuseColors.Accent,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Muat Ulang Ruang", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (room.isLoadingMessages && room.messages.isEmpty()) {
                    item(key = "loading_space") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                                color = MuseColors.Accent
                            )
                        }
                    }
                } else if (room.messages.isEmpty()) {
                    item(key = "empty_space") {
                        EditorialCard(
                            shape = RoundedCornerShape(22.dp),
                            containerColor = MuseColors.SurfaceWhite,
                            borderColor = MuseColors.BorderSubtle,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Ruang privat #${room.config.normalizedRoom} siap",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary
                                )
                                Text(
                                    text = "Ketik @ di bawah untuk memilih satu atau beberapa akun Muse, lalu kirim pesan. Balasan masuk otomatis ke ruang ini.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary
                                )
                                if (room.members.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        room.members.forEach { member ->
                                            Surface(
                                                onClick = {
                                                    if (member.hasSavedCookie) {
                                                        room.insertMention(member)
                                                    } else {
                                                        onOpenAccount(member.account)
                                                    }
                                                },
                                                shape = CircleShape,
                                                color = if (member.hasSavedCookie) MuseColors.AccentSoft else MuseColors.SurfaceSoft,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (member.hasSavedCookie) MuseColors.AccentBorder else MuseColors.BorderSubtle
                                                )
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    AccountAvatar(
                                                        account = member.account,
                                                        size = 22.dp,
                                                        showLiveDot = member.hasSavedCookie
                                                    )
                                                    Text(
                                                        text = if (member.hasSavedCookie) "@${member.mention}" else "${member.account.label} (Login)",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = if (member.hasSavedCookie) MuseColors.AccentText else MuseColors.TextSecondary,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(room.messages, key = { it.id }) { msg ->
                        SwipeableReplyMessageItem(
                            message = msg,
                            members = room.members,
                            onSwipeReply = { swipedMsg ->
                                // Tagging only; the account wakes on send.
                                room.startReplyTo(swipedMsg)
                                runCatching { composerFocusRequester.requestFocus() }
                                localError = null
                            },
                            onSwipeTagOnly = { swipedMsg ->
                                room.tagMemberOnlyFromMessage(swipedMsg)
                                runCatching { composerFocusRequester.requestFocus() }
                                localError = null
                            },
                            onDeleteMessage = { targetMsg ->
                                room.deleteMessage(targetMsg)
                            },
                            onResendMessage = { targetMsg ->
                                room.resendMessageToAgents(targetMsg)
                            }
                        )
                    }
                }
            }
        }

        // @ Mention Autocomplete Popup (triggers automatically when typing "@")
        if (mentionSuggestions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MuseColors.SurfaceWhite,
                border = BorderStroke(1.dp, MuseColors.AccentBorder),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .heightIn(max = 210.dp)
            ) {
                LazyColumn(contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(mentionSuggestions, key = { "suggest_${it.account.id}" }) { member ->
                        val isWarm = member.account.id in warmAccountIds
                        val isSelected = member.account.id in room.selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    room.insertMention(member)
                                    localError = null
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AccountAvatar(account = member.account, size = 34.dp, showLiveDot = isWarm)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = member.account.label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${member.mention}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = MuseColors.TextSecondary
                                )
                            }
                            if (isSelected) {
                                Surface(shape = CircleShape, color = MuseColors.AccentSoft) {
                                    Text(
                                        text = "Dipilih",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MuseColors.AccentText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom composer bar
        Surface(
            color = MuseColors.SurfaceWhite,
            border = BorderStroke(1.dp, MuseColors.BorderSubtle),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Swipe-to-reply active banner
                val replyTarget = room.replyingTo
                if (replyTarget != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.SurfaceSoft,
                        border = BorderStroke(1.dp, MuseColors.AccentBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .clip(CircleShape)
                                    .background(MuseColors.Accent)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = "Membalas ${replyTarget.sender}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.AccentText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = replyTarget.text.replace('\n', ' ').trim(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                onClick = { room.clearReplyTarget() },
                                shape = CircleShape,
                                color = Color.Transparent
                            ) {
                                Box(
                                    modifier = Modifier.size(28.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Batalkan balasan",
                                        tint = MuseColors.TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Selected Muse account chips (clearly show selected account names)
                if (selectedMembers.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ke:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MuseColors.TextMuted
                        )
                        selectedMembers.forEach { member ->
                            SelectedRecipientChip(
                                member = member,
                                onRemove = { room.removeSelectedMember(member) }
                            )
                        }
                    }
                }

                // Voice call: only the selected (tagged) accounts take part.
                if (selectedMembers.isNotEmpty() || room.callMemberIds.isNotEmpty()) {
                    val callActive = room.callMemberIds.isNotEmpty()
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (callActive) MuseColors.AccentSoft else MuseColors.SurfaceSoft,
                        border = BorderStroke(1.dp, MuseColors.AccentBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (callActive) Icons.Rounded.Call else Icons.Rounded.CallEnd,
                                contentDescription = null,
                                tint = MuseColors.Accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (callActive) {
                                    "Call aktif. Ketuk mic, bicara, lalu Stop: jawaban dibacakan."
                                } else {
                                    "Call suara dengan akun terpilih (${selectedMembers.size})"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (callActive) "Akhiri" else "Mulai Call",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (callActive) MuseColors.StatusDanger else MuseColors.Accent,
                                modifier = Modifier
                                    .clickable {
                                        if (callActive) {
                                            room.endCall()
                                        } else {
                                            room.startCall(selectedMembers)
                                            // Explicit call: wake only its participants.
                                            selectedMembers.forEach { onWakeAccount(it.account) }
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                val activeStatus = room.dispatchStatus
                if (!activeStatus.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.AccentSoft,
                        border = BorderStroke(1.dp, MuseColors.AccentBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MuseColors.Accent
                            )
                            Text(
                                text = activeStatus,
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.AccentText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Batal",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.StatusDanger,
                                modifier = Modifier
                                    .clickable { room.cancelDispatch() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Live microphone recording OR Whisper transcription status bar
                if (isRecordingVoice) {
                    val mm = recordingSeconds / 60
                    val ss = recordingSeconds % 60
                    val timerText = String.format(Locale.US, "%d:%02d", mm, ss)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.StatusDanger.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, MuseColors.StatusDanger.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(MuseColors.StatusDanger)
                            )
                            Text(
                                text = "Mendengarkan  $timerText  •  Ketuk Stop untuk selesai",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MuseColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Batal",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.StatusDanger,
                                modifier = Modifier
                                    .clickable { cancelVoiceCapture() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Pending local file attachment chips
                if (room.pendingAttachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        room.pendingAttachments.forEach { file ->
                            PendingAttachmentChip(
                                attachment = file,
                                onRemove = { room.removeAttachment(file.id) }
                            )
                        }
                    }
                }

                val shownError = localError ?: room.errorMessage
                if (!shownError.isNullOrBlank()) {
                    Text(
                        text = shownError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.StatusDanger
                    )
                }

                val canSendNow = (room.hasMessageBodyText() || room.pendingAttachments.isNotEmpty()) &&
                    !isRecordingVoice

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = {
                            if (room.activeMentionQuery() == null) {
                                val sep = if (room.draft.isEmpty() || room.draft.endsWith(" ")) "" else " "
                                room.draft = "${room.draft}$sep@"
                            }
                            localError = null
                        },
                        enabled = room.members.isNotEmpty() && !isRecordingVoice,
                        shape = CircleShape,
                        color = MuseColors.AccentSoft,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = "Pilih akun Muse (@)",
                                tint = MuseColors.Accent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            runCatching { attachFilesLauncher.launch(arrayOf("*/*")) }
                                .onFailure { localError = "Tidak bisa membuka pemilih file." }
                        },
                        enabled = !room.isSending && !isRecordingVoice,
                        shape = CircleShape,
                        color = if (room.pendingAttachments.isNotEmpty()) MuseColors.Accent else MuseColors.AccentSoft,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = "Lampirkan file",
                                tint = if (room.pendingAttachments.isNotEmpty()) Color.White else MuseColors.Accent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = draftFieldValue,
                        onValueChange = { value ->
                            draftFieldValue = value
                            room.draft = value.text
                            localError = null
                        },
                        placeholder = {
                            Text(
                                text = "Ketik @akun atau pesan...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.TextMuted
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MuseColors.Accent,
                            unfocusedBorderColor = MuseColors.BorderStrong,
                            focusedContainerColor = MuseColors.SurfaceSoft,
                            unfocusedContainerColor = MuseColors.SurfaceSoft,
                            focusedTextColor = MuseColors.TextPrimary,
                            unfocusedTextColor = MuseColors.TextPrimary,
                            cursorColor = MuseColors.Accent
                        ),
                        maxLines = 4,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(composerFocusRequester)
                    )

                    Surface(
                        onClick = {
                            when {
                                isRecordingVoice -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    stopAndTranscribeVoice()
                                }
                                canSendNow -> {
                                    if (room.config.isConfigured) {
                                        localError = room.send(context)
                                        runCatching { composerFocusRequester.requestFocus() }
                                    } else {
                                        room.refreshNow()
                                    }
                                }
                                else -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        startVoiceCapture()
                                    } else {
                                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            }
                        },
                        enabled = !room.isSending,
                        shape = CircleShape,
                        color = if (isRecordingVoice) MuseColors.StatusDanger else MuseColors.Accent,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (room.isSending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = when {
                                        isRecordingVoice -> Icons.Rounded.Stop
                                        canSendNow -> Icons.AutoMirrored.Rounded.Send
                                        else -> Icons.Rounded.Mic
                                    },
                                    contentDescription = when {
                                        isRecordingVoice -> "Hentikan rekaman dan transkrip"
                                        canSendNow -> "Kirim pesan ke Space"
                                        else -> "Rekam suara ke teks"
                                    },
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingAttachmentChip(
    attachment: PendingGroupAttachment,
    onRemove: () -> Unit
) {
    val isImage = attachment.mimeType.startsWith("image/", ignoreCase = true)
    val sizeText = formatAttachmentSize(attachment.sizeBytes)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MuseColors.SurfaceSoft,
        border = BorderStroke(1.dp, MuseColors.AccentBorder)
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (isImage) Icons.Rounded.Image else Icons.Rounded.InsertDriveFile,
                contentDescription = null,
                tint = MuseColors.Accent,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = if (sizeText.isNotEmpty()) "${attachment.fileName} ($sizeText)" else attachment.fileName,
                style = MaterialTheme.typography.labelMedium,
                color = MuseColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp)
            )
            Surface(
                onClick = onRemove,
                shape = CircleShape,
                color = Color.Transparent
            ) {
                Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Hapus lampiran",
                        tint = MuseColors.TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeableReplyMessageItem(
    message: SpaceMessage,
    members: List<RoomMember>,
    onSwipeReply: (SpaceMessage) -> Unit,
    onSwipeTagOnly: (SpaceMessage) -> Unit,
    onDeleteMessage: (SpaceMessage) -> Unit,
    onResendMessage: (SpaceMessage) -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val maxDragPx = with(density) { 78.dp.toPx() }
    val triggerPx = with(density) { 48.dp.toPx() }
    val offsetX = remember(message.id) { Animatable(0f) }
    var hapticTriggered by remember(message.id) { mutableStateOf(false) }

    val leftProgress = ((-offsetX.value) / triggerPx).coerceIn(0f, 1f)
    val rightProgress = ((offsetX.value) / triggerPx).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(message.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val current = offsetX.value
                        hapticTriggered = false
                        when {
                            -current >= triggerPx -> onSwipeReply(message)
                            current >= triggerPx -> onSwipeTagOnly(message)
                        }
                        scope.launch {
                            offsetX.animateTo(0f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 500f))
                        }
                    },
                    onDragCancel = {
                        hapticTriggered = false
                        scope.launch {
                            offsetX.animateTo(0f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 500f))
                        }
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (offsetX.value + dragAmount).coerceIn(-maxDragPx, maxDragPx)
                        scope.launch { offsetX.snapTo(next) }
                        val absNext = kotlin.math.abs(next)
                        if (!hapticTriggered && absNext >= triggerPx) {
                            hapticTriggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        } else if (hapticTriggered && absNext < triggerPx * 0.7f) {
                            hapticTriggered = false
                        }
                    }
                )
            }
    ) {
        // Right swipe indicator: tag name only (@)
        if (rightProgress > 0.05f) {
            Surface(
                shape = CircleShape,
                color = if (rightProgress >= 1f) MuseColors.Accent else MuseColors.AccentSoft,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(34.dp)
                    .alpha(rightProgress)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.AlternateEmail,
                        contentDescription = "Tag nama akun",
                        tint = if (rightProgress >= 1f) Color.White else MuseColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Left swipe indicator: quote reply
        if (leftProgress > 0.05f) {
            Surface(
                shape = CircleShape,
                color = if (leftProgress >= 1f) MuseColors.Accent else MuseColors.AccentSoft,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(34.dp)
                    .alpha(leftProgress)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = "Balas pesan ini",
                        tint = if (leftProgress >= 1f) Color.White else MuseColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
        ) {
            SpaceMessageBubble(
                message = message,
                members = members,
                onReplyClick = { onSwipeReply(message) },
                onDeleteClick = { onDeleteMessage(message) },
                onResendClick = if (message.role != "agent") ({ onResendMessage(message) }) else null
            )
        }
    }
}

@Composable
private fun SpaceMessageBubble(
    message: SpaceMessage,
    members: List<RoomMember>,
    onReplyClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onResendClick: (() -> Unit)? = null
) {
    var menuExpanded by remember(message.id) { mutableStateOf(false) }
    val isUser = message.role != "agent"
    val matchedAccount = remember(members, message.sender) {
        members.firstOrNull {
            it.account.label.equals(message.sender, ignoreCase = true) ||
                it.mention.equals(message.sender, ignoreCase = true)
        }?.account
    }
    val timeText = remember(message.createdAt) {
        if (message.createdAt > 0L) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.createdAt))
        } else {
            ""
        }
    }

    if (isUser) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF1E1D1B),
            border = BorderStroke(1.dp, Color(0xFF2E2C28)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = message.sender,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFD6D2C9),
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (timeText.isNotEmpty()) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                color = Color(0xFFA6A198)
                            )
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { menuExpanded = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Aksi pesan",
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            MessageActionDropdown(
                                expanded = menuExpanded,
                                onDismiss = { menuExpanded = false },
                                onReply = {
                                    menuExpanded = false
                                    onReplyClick()
                                },
                                onResend = onResendClick?.let { resend ->
                                    {
                                        menuExpanded = false
                                        resend()
                                    }
                                },
                                onDelete = {
                                    menuExpanded = false
                                    onDeleteClick()
                                }
                            )
                        }
                    }
                }
                SelectionContainer {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                }
            }
        }
    } else {
        EditorialCard(
            shape = RoundedCornerShape(18.dp),
            containerColor = MuseColors.SurfaceWhite,
            borderColor = MuseColors.BorderSubtle,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (matchedAccount != null) {
                        AccountAvatar(account = matchedAccount, size = 28.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MuseColors.AccentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = message.sender.take(1).uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.AccentText
                            )
                        }
                    }
                    Text(
                        text = message.sender,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MuseColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (timeText.isNotEmpty()) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                color = MuseColors.TextMuted
                            )
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { menuExpanded = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Aksi pesan",
                                    tint = MuseColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            MessageActionDropdown(
                                expanded = menuExpanded,
                                onDismiss = { menuExpanded = false },
                                onReply = {
                                    menuExpanded = false
                                    onReplyClick()
                                },
                                onResend = onResendClick?.let { resend ->
                                    {
                                        menuExpanded = false
                                        resend()
                                    }
                                },
                                onDelete = {
                                    menuExpanded = false
                                    onDeleteClick()
                                }
                            )
                        }
                    }
                }
                SelectionContainer {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MuseColors.TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageActionDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onResend: (() -> Unit)? = null,
    onDelete: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite
    ) {
        DropdownMenuItem(
            text = { Text("Balas", color = MuseColors.TextPrimary) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = null,
                    tint = MuseColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = onReply
        )
        if (onResend != null) {
            DropdownMenuItem(
                text = { Text("Kirim ulang ke Muse", color = MuseColors.TextPrimary) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = null,
                        tint = MuseColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = onResend
            )
        }
        DropdownMenuItem(
            text = { Text("Hapus", color = MuseColors.StatusDanger) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MuseColors.StatusDanger,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = onDelete
        )
    }
}

@Composable
private fun SelectedRecipientChip(
    member: RoomMember,
    onRemove: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MuseColors.AccentSoft,
        border = BorderStroke(1.dp, MuseColors.AccentBorder)
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onRemove)
                .padding(start = 5.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            AccountAvatar(account = member.account, size = 20.dp)
            Text(
                text = member.account.label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MuseColors.AccentText,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Hapus ${member.account.label}",
                tint = MuseColors.AccentText,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
