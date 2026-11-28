package com.example.presentation.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.GoalCategory
import com.example.domain.model.PreferredTimeOfDay
import com.example.presentation.LifePathViewModel

private data class OnboardingBubble(val fromCoach: Boolean, val text: String)

private val onboardingQuestions = listOf(
    "Welcome to LifePath AI! I'm your personal development coach. First, what is your most important ambition right now?",
    "Great vision. What are up to three main goals you'd like to make progress on over the next few months?",
    "How much time can you realistically dedicate each day to your personal goals? (Pick an option or type hours)",
    "What skills, strengths, or experience do you already bring to the table?",
    "What difficulties or obstacles usually make staying consistent challenging?",
    "Which areas of life would you like to improve most? Tap as many as you like.",
    "Finally, when do you generally prefer to complete your focused activities?"
)

// SCREEN 6: OnboardingChatScreen
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingChatScreen(
    viewModel: LifePathViewModel,
    onFinishedToHome: () -> Unit,
    onFinishedToRoadmapReview: () -> Unit
) {
    var stepIndex by remember { mutableIntStateOf(0) }
    var textInput by remember { mutableStateOf("") }

    var ambition by remember { mutableStateOf("") }
    var mainGoals by remember { mutableStateOf("") }
    var dailyHours by remember { mutableDoubleStateOf(2.0) }
    var skills by remember { mutableStateOf("") }
    var challenges by remember { mutableStateOf("") }
    val selectedAreas = remember { mutableStateListOf<String>() }
    var preferredTime by remember { mutableStateOf(PreferredTimeOfDay.MORNING) }

    val bubbles = remember {
        mutableStateListOf(OnboardingBubble(fromCoach = true, text = onboardingQuestions[0]))
    }
    val listState = rememberLazyListState()

    LaunchedEffect(bubbles.size) {
        if (bubbles.isNotEmpty()) listState.animateScrollToItem(bubbles.lastIndex)
    }

    fun advanceWithAnswer(displayAnswer: String) {
        bubbles.add(OnboardingBubble(fromCoach = false, text = displayAnswer))
        textInput = ""
        if (stepIndex < onboardingQuestions.lastIndex) {
            stepIndex += 1
            bubbles.add(OnboardingBubble(fromCoach = true, text = onboardingQuestions[stepIndex]))
        } else {
            stepIndex += 1
            bubbles.add(
                OnboardingBubble(
                    fromCoach = true,
                    text = "Thank you! I've saved your coaching profile. Would you like me to generate your first AI Goal Roadmap now, or jump straight into your Dashboard?"
                )
            )
        }
    }

    fun submitCurrentStep() {
        when (stepIndex) {
            0 -> {
                ambition = textInput.trim()
                advanceWithAnswer(ambition.ifBlank { "Skipped for now" })
            }
            1 -> {
                mainGoals = textInput.trim()
                advanceWithAnswer(mainGoals.ifBlank { "Skipped for now" })
            }
            2 -> {
                val parsed = textInput.trim().toDoubleOrNull()
                if (parsed != null && parsed in 0.5..16.0) dailyHours = parsed
                advanceWithAnswer("${"%.1f".format(dailyHours)} hours / day")
            }
            3 -> {
                skills = textInput.trim()
                advanceWithAnswer(skills.ifBlank { "Skipped for now" })
            }
            4 -> {
                challenges = textInput.trim()
                advanceWithAnswer(challenges.ifBlank { "Skipped for now" })
            }
            5 -> {
                val summary = if (selectedAreas.isEmpty()) "General Personal Growth" else selectedAreas.joinToString(", ")
                advanceWithAnswer(summary)
            }
            6 -> {
                advanceWithAnswer(preferredTime.label)
            }
        }
    }

    val isInterviewDone = stepIndex >= onboardingQuestions.size
    val progress = (stepIndex.toFloat() / onboardingQuestions.size.toFloat()).coerceIn(0f, 1f)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AI Coach Setup", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (isInterviewDone) "Ready to launch" else "Question ${stepIndex + 1} of ${onboardingQuestions.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (!isInterviewDone) {
                        TextButton(
                            onClick = { advanceWithAnswer("Skipped") },
                            modifier = Modifier.testTag("onboarding_skip_question")
                        ) {
                            Text("Skip")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .testTag("onboarding_chat_screen")
        ) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp),
                strokeCap = StrokeCap.Round
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { Spacer(Modifier.height(8.dp)) }
                items(bubbles) { bubble ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (bubble.fromCoach) Arrangement.Start else Arrangement.End,
                        verticalAlignment = Alignment.Top
                    ) {
                        if (bubble.fromCoach) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "AI Coach",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Surface(
                            color = if (bubble.fromCoach) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 18.dp,
                                bottomStart = if (bubble.fromCoach) 4.dp else 18.dp,
                                bottomEnd = if (bubble.fromCoach) 18.dp else 4.dp
                            ),
                            tonalElevation = if (bubble.fromCoach) 1.dp else 0.dp,
                            modifier = Modifier.fillMaxWidth(0.82f)
                        ) {
                            Text(
                                text = bubble.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (bubble.fromCoach) MaterialTheme.colorScheme.onSurface else Color.White,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }

            // Interactive bottom panel tailored to current question
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (isInterviewDone) {
                        Button(
                            onClick = {
                                viewModel.completeOnboarding(
                                    ambition = ambition,
                                    mainGoals = mainGoals,
                                    dailyHours = dailyHours,
                                    skills = skills,
                                    challenges = challenges,
                                    focusAreas = selectedAreas.toList(),
                                    preferredTime = preferredTime,
                                    generateInitialRoadmap = true
                                ) { hasDraft ->
                                    if (hasDraft) onFinishedToRoadmapReview() else onFinishedToHome()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("onboarding_generate_roadmap_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Generate My Initial AI Roadmap")
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                viewModel.completeOnboarding(
                                    ambition = ambition,
                                    mainGoals = mainGoals,
                                    dailyHours = dailyHours,
                                    skills = skills,
                                    challenges = challenges,
                                    focusAreas = selectedAreas.toList(),
                                    preferredTime = preferredTime,
                                    generateInitialRoadmap = false
                                ) { onFinishedToHome() }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("onboarding_go_dashboard_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text("Save & Go to Dashboard")
                        }
                    } else {
                        when (stepIndex) {
                            2 -> {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(0.5, 1.0, 1.5, 2.0, 3.0, 4.0).forEach { hrs ->
                                        FilterChip(
                                            selected = dailyHours == hrs,
                                            onClick = { dailyHours = hrs },
                                            label = { Text("${hrs}h / day") }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { submitCurrentStep() },
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_confirm_hours")
                                ) {
                                    Text("Confirm ${dailyHours}h Daily")
                                }
                            }
                            5 -> {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    GoalCategory.entries.forEach { cat ->
                                        val sel = selectedAreas.contains(cat.label)
                                        FilterChip(
                                            selected = sel,
                                            onClick = {
                                                if (sel) selectedAreas.remove(cat.label) else selectedAreas.add(cat.label)
                                            },
                                            label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { submitCurrentStep() },
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_confirm_areas")
                                ) {
                                    Text("Continue (${selectedAreas.size} selected)")
                                }
                            }
                            6 -> {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PreferredTimeOfDay.entries.forEach { slot ->
                                        FilterChip(
                                            selected = preferredTime == slot,
                                            onClick = { preferredTime = slot },
                                            label = { Text(slot.label) }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = { submitCurrentStep() },
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("onboarding_confirm_time")
                                ) {
                                    Text("Confirm ${preferredTime.label}")
                                }
                            }
                            else -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = textInput,
                                        onValueChange = { textInput = it },
                                        placeholder = { Text("Type your answer...") },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("onboarding_text_input"),
                                        shape = MaterialTheme.shapes.medium,
                                        maxLines = 3
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    IconButton(
                                        onClick = { submitCurrentStep() },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                            .testTag("onboarding_send_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = "Send answer",
                                            tint = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
