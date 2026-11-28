package com.example.presentation.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.AiTone
import com.example.domain.model.GoalCategory
import com.example.domain.model.PreferredTimeOfDay
import com.example.presentation.LifePathViewModel
import com.example.ui.components.LifePathCard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    viewModel: LifePathViewModel,
    onBack: () -> Unit,
    onRerunOnboarding: () -> Unit
) {
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()

    var displayName by remember(profile?.userId, profile?.displayName) { mutableStateOf(profile?.displayName ?: "") }
    var ambition by remember(profile?.userId, profile?.ambition) { mutableStateOf(profile?.ambition ?: "") }
    var mainGoals by remember(profile?.userId, profile?.mainGoalsSummary) { mutableStateOf(profile?.mainGoalsSummary ?: "") }
    var dailyHours by remember(profile?.userId, profile?.availableDailyHours) {
        mutableFloatStateOf((profile?.availableDailyHours ?: 2.0).toFloat())
    }
    var skills by remember(profile?.userId, profile?.currentSkills) { mutableStateOf(profile?.currentSkills ?: "") }
    var challenges by remember(profile?.userId, profile?.challenges) { mutableStateOf(profile?.challenges ?: "") }
    var preferredTime by remember(profile?.userId, profile?.preferredTimeOfDay) {
        mutableStateOf(profile?.preferredTimeOfDay ?: PreferredTimeOfDay.MORNING)
    }
    var aiTone by remember(profile?.userId, profile?.aiTone) {
        mutableStateOf(profile?.aiTone ?: AiTone.ENCOURAGING)
    }
    val selectedFocusAreas = remember(profile?.userId, profile?.focusAreas) {
        mutableStateListOf<String>().apply { addAll(profile?.focusAreas.orEmpty()) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Personal Profile") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("profile_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Identity Header
            LifePathCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Person,
                            contentDescription = "Avatar",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(profile?.displayName?.ifBlank { "LifePath Member" } ?: "LifePath Member", style = MaterialTheme.typography.titleMedium)
                        Text(profile?.email ?: "Signed in with Google", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Display Name") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_name_input")
            )

            OutlinedTextField(
                value = ambition,
                onValueChange = { ambition = it },
                label = { Text("Primary Ambition") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = mainGoals,
                onValueChange = { mainGoals = it },
                label = { Text("Main Focus Goals") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            LifePathCard {
                Text(
                    text = "Available Daily Hours: ${"%.1f".format(dailyHours)} hrs/day",
                    style = MaterialTheme.typography.titleSmall
                )
                Slider(
                    value = dailyHours,
                    onValueChange = { dailyHours = it },
                    valueRange = 0.5f..8f,
                    steps = 14
                )
            }

            OutlinedTextField(
                value = skills,
                onValueChange = { skills = it },
                label = { Text("Current Skills & Strengths") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = challenges,
                onValueChange = { challenges = it },
                label = { Text("Current Challenges & Obstacles") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Focus Areas", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GoalCategory.entries.forEach { cat ->
                        val selected = selectedFocusAreas.contains(cat.label)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (selected) selectedFocusAreas.remove(cat.label)
                                else if (selectedFocusAreas.size < 12) selectedFocusAreas.add(cat.label)
                            },
                            label = { Text(cat.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Preferred Productive Time", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PreferredTimeOfDay.entries.forEach { t ->
                        FilterChip(
                            selected = preferredTime == t,
                            onClick = { preferredTime = t },
                            label = { Text(t.label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("AI Coach Tone", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiTone.entries.forEach { tone ->
                        FilterChip(
                            selected = aiTone == tone,
                            onClick = { aiTone = tone },
                            label = { Text(tone.label) }
                        )
                    }
                }
            }

            Button(
                onClick = {
                    viewModel.updateProfile(
                        displayName = displayName,
                        ambition = ambition,
                        mainGoalsSummary = mainGoals,
                        availableDailyHours = dailyHours.toDouble(),
                        currentSkills = skills,
                        challenges = challenges,
                        focusAreas = selectedFocusAreas.toList(),
                        preferredTime = preferredTime,
                        aiTone = aiTone
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("profile_save_button")
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Save Profile")
            }

            OutlinedButton(
                onClick = onRerunOnboarding,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("profile_rerun_onboarding_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Re-run AI Onboarding Interview")
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
