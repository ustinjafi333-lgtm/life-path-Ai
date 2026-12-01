package com.example.presentation.coach

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.CoachModelMode
import com.example.domain.model.CoachSender
import com.example.domain.model.GroundedSource
import com.example.domain.model.LiveVoiceState
import com.example.presentation.LifePathViewModel
import com.example.ui.components.EmptyStateView
import com.example.ui.components.OfflineBanner
import com.example.utils.AudioRecorderHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AICoachScreen(
    viewModel: LifePathViewModel,
    isOnline: Boolean,
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val messages by viewModel.coachMessages.collectAsStateWithLifecycle()
    val streamingText by viewModel.coachStreamingText.collectAsStateWithLifecycle()
    val streamingSources by viewModel.coachStreamingSources.collectAsStateWithLifecycle()
    val messageSources by viewModel.coachMessageSources.collectAsStateWithLifecycle()
    val coachError by viewModel.coachError.collectAsStateWithLifecycle()
    val coachErrorIsConfig by viewModel.coachErrorIsConfig.collectAsStateWithLifecycle()
    val isSending by viewModel.isSendingCoachMessage.collectAsStateWithLifecycle()
    val modelMode by viewModel.coachModelMode.collectAsStateWithLifecycle()
    val searchGroundingEnabled by viewModel.coachSearchGroundingEnabled.collectAsStateWithLifecycle()
    val isTranscribing by viewModel.isTranscribingAudio.collectAsStateWithLifecycle()
    val liveVoiceState by viewModel.liveVoiceState.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var showClearDialog by remember { mutableStateOf(false) }
    var showLiveVoiceDialog by remember { mutableStateOf(false) }
    var isRecordingAudio by remember { mutableStateOf(false) }
    var pendingMicAction by remember { mutableStateOf<String?>(null) }

    val audioRecorder = remember(context) { AudioRecorderHelper(context) }
    val listState = rememberLazyListState()

    DisposableEffect(Unit) {
        onDispose {
            audioRecorder.stopAndCleanup()
            viewModel.stopLiveVoiceCoach()
        }
    }

    fun beginAudioRecording() {
        val started = audioRecorder.startRecording()
        if (started.isSuccess) {
            isRecordingAudio = true
        } else {
            viewModel.showMessage(started.exceptionOrNull()?.localizedMessage ?: "Microphone recording failed.")
        }
    }

    fun stopAndTranscribeAudio() {
        isRecordingAudio = false
        val audioResult = audioRecorder.stopAndReadBytes()
        if (audioResult.isSuccess) {
            viewModel.transcribeAudioBytes(audioResult.getOrThrow()) { transcript ->
                inputText = if (inputText.isBlank()) transcript else "$inputText $transcript"
            }
        } else {
            viewModel.showMessage(audioResult.exceptionOrNull()?.localizedMessage ?: "Recording was too short.")
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (!granted) {
            viewModel.showMessage("Microphone permission is needed for Voice Coach and audio transcription.")
            return@rememberLauncherForActivityResult
        }
        when (action) {
            "transcribe" -> beginAudioRecording()
            "live" -> {
                showLiveVoiceDialog = true
                viewModel.startLiveVoiceCoach()
            }
        }
    }

    fun requestMicAndRun(action: String) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            when (action) {
                "transcribe" -> beginAudioRecording()
                "live" -> {
                    showLiveVoiceDialog = true
                    viewModel.startLiveVoiceCoach()
                }
            }
        } else {
            pendingMicAction = action
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val quickPrompts = listOf(
        "What should I focus on today?",
        "Which goals need attention?",
        "Find top current resources for my main goal",
        "Reorganize my schedule sustainably"
    )

    LaunchedEffect(messages.size, streamingText) {
        val target = messages.size + (if (streamingText != null) 1 else 0)
        if (target > 0) {
            listState.animateScrollToItem(target - 1)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI Coach") },
                actions = {
                    FilledTonalButton(
                        onClick = { requestMicAndRun("live") },
                        enabled = isOnline,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("coach_live_voice_button")
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Live Voice")
                    }
                    if (messages.isNotEmpty()) {
                        IconButton(
                            onClick = { showClearDialog = true },
                            modifier = Modifier.testTag("coach_clear_button")
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear conversation")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!isOnline) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    OfflineBanner(isOnline = false)
                }
            }

            // Reasoning Mode & Google Search Grounding Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = searchGroundingEnabled,
                    onClick = { viewModel.toggleCoachSearchGrounding() },
                    leadingIcon = {
                        Icon(Icons.Rounded.TravelExplore, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Study Resources") },
                    modifier = Modifier.testTag("coach_search_grounding_chip")
                )
                CoachModelMode.entries.forEach { mode ->
                    FilterChip(
                        selected = modelMode == mode,
                        onClick = { viewModel.setCoachModelMode(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("coach_mode_${mode.name.lowercase()}")
                    )
                }
            }

            if (coachError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("coach_error_banner"),
                    shape = MaterialTheme.shapes.small
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = coachError ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (coachErrorIsConfig) {
                                TextButton(onClick = onOpenSettings) {
                                    Text("Open Settings")
                                }
                            } else if (messages.lastOrNull()?.sender == CoachSender.USER && !isSending) {
                                TextButton(onClick = { viewModel.retryLastCoachMessage() }) {
                                    Text("Retry")
                                }
                            }
                            TextButton(onClick = { viewModel.dismissCoachError() }) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }

            // Messages Thread
            if (messages.isEmpty() && streamingText == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStateView(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "LifePath AI Personal Coach",
                        subtitle = "Chat by text, tap the microphone to dictate, or toggle Study Resources for grounded learning recommendations powered by Z.AI GLM-4.5 & Gemini AI."
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        ChatBubble(
                            isUser = msg.sender == CoachSender.USER,
                            text = msg.content,
                            sources = messageSources[msg.id].orEmpty(),
                            onOpenSource = { uri ->
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                                }
                            }
                        )
                    }
                    if (streamingText != null) {
                        item(key = "streaming_bubble") {
                            ChatBubble(
                                isUser = false,
                                text = streamingText.orEmpty().ifBlank { "Thinking..." },
                                sources = streamingSources,
                                isStreaming = true,
                                onOpenSource = { uri ->
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Quick Prompt Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickPrompts.forEach { prompt ->
                    AssistChip(
                        onClick = {
                            if (isOnline && !isSending && streamingText == null) {
                                viewModel.sendCoachMessage(prompt)
                            }
                        },
                        enabled = isOnline && !isSending && streamingText == null,
                        label = { Text(prompt, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            // Recording / Transcribing Indicator
            if (isRecordingAudio || isTranscribing) {
                Surface(
                    color = if (isRecordingAudio) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = MaterialTheme.shapes.small
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isTranscribing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Transcribing audio with Gemini AI...", style = MaterialTheme.typography.labelMedium)
                        } else {
                            Icon(Icons.Rounded.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Text("Recording audio... Tap Stop to transcribe.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }

            // Input Row with Audio Transcription Mic & Send
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalIconButton(
                    onClick = {
                        if (isRecordingAudio) stopAndTranscribeAudio()
                        else requestMicAndRun("transcribe")
                    },
                    enabled = isOnline && !isTranscribing && !isSending && streamingText == null,
                    colors = if (isRecordingAudio) {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("coach_transcribe_mic_button")
                ) {
                    Icon(
                        imageVector = if (isRecordingAudio) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isRecordingAudio) "Stop recording and transcribe" else "Record audio to transcribe"
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("coach_message_input"),
                    placeholder = { Text(if (isOnline) "Ask your AI coach..." else "Reconnect to chat") },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.large
                )

                FilledIconButton(
                    onClick = {
                        val toSend = inputText.trim()
                        if (toSend.isNotEmpty() && !isSending && streamingText == null) {
                            inputText = ""
                            viewModel.sendCoachMessage(toSend)
                        }
                    },
                    enabled = isOnline && !isSending && streamingText == null && !isTranscribing && inputText.isNotBlank(),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("coach_send_button")
                ) {
                    if (isSending || streamingText != null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send Message")
                    }
                }
            }
        }
    }

    // Live Voice Conversation Dialog (Gemini Live Voice)
    if (showLiveVoiceDialog) {
        val pulseTransition = rememberInfiniteTransition(label = "voice_pulse")
        val pulseScale by pulseTransition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "pulse_scale"
        )
        AlertDialog(
            onDismissRequest = {
                viewModel.stopLiveVoiceCoach()
                showLiveVoiceDialog = false
            },
            title = { Text("LifePath AI Live Voice") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .scale(if (liveVoiceState is LiveVoiceState.Active) pulseScale else 1f)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (liveVoiceState is LiveVoiceState.Connecting) {
                            CircularProgressIndicator(modifier = Modifier.size(34.dp))
                        } else {
                            Icon(
                                Icons.Rounded.GraphicEq,
                                contentDescription = "Live Voice Active",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    val statusText = when (val st = liveVoiceState) {
                        LiveVoiceState.Idle -> "Ready to start live voice conversation."
                        LiveVoiceState.Connecting -> "Connecting to Gemini Live Voice..."
                        LiveVoiceState.Active -> "Live voice active — speak naturally about your goals, habits, or daily plan."
                        is LiveVoiceState.Error -> st.message
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = if (liveVoiceState is LiveVoiceState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.stopLiveVoiceCoach()
                        showLiveVoiceDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("coach_live_voice_end_button")
                ) {
                    Icon(Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("End Call")
                }
            },
            dismissButton = if (liveVoiceState is LiveVoiceState.Error) {
                {
                    TextButton(onClick = { viewModel.startLiveVoiceCoach() }) {
                        Text("Retry")
                    }
                }
            } else null
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Conversation?") },
            text = { Text("This deletes your current AI Coach message history from your workspace.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDialog = false
                        viewModel.clearCoachHistory()
                    }
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatBubble(
    isUser: Boolean,
    text: String,
    sources: List<GroundedSource>,
    isStreaming: Boolean = false,
    onOpenSource: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 316.dp),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isStreaming) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Generating response...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        if (!isUser && sources.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.widthIn(max = 316.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                sources.take(4).forEach { src ->
                    AssistChip(
                        onClick = { onOpenSource(src.uri) },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = {
                            Text(
                                text = src.title,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    }
}
