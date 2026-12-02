package com.jetbase.telehealth.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.jetbase.telehealth.data.SymptomEngine
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens

class SymptomCheckerViewModel {
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var answers by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var step by mutableStateOf(0)
        private set
    var result by mutableStateOf<SymptomEngine.Assessment?>(null)
        private set

    private val followUps get() = SymptomEngine.followUpsFor(selected)
    val totalSteps get() = followUps.size + 2

    fun toggle(id: String) {
        selected = if (id in selected) selected - id else selected + id
        answers = emptyMap()
        result = null
    }

    fun answer(questionId: String, optionId: String) {
        answers = answers + (questionId to optionId)
    }

    fun next() {
        if (step < followUps.size) step++ else assess()
    }

    fun back() {
        if (step > 0) step--
        result = null
    }

    fun assess() {
        result = SymptomEngine.assess(selected, answers)
        step = followUps.size + 1
    }

    fun restart() {
        selected = emptySet(); answers = emptyMap(); step = 0; result = null
    }

    fun currentQuestion() = followUps.getOrNull(step - 1)
}

@Composable
fun SymptomCheckerScreen(navController: NavController) {
    val vm = remember { SymptomCheckerViewModel() }
    val tokens = TeleHealthThemeTokens.colors
    val question = vm.currentQuestion()
    val result = vm.result
    var search by remember { mutableStateOf("") }

    val progress by animateFloatAsState(
        targetValue = ((vm.step + 1f) / vm.totalSteps.coerceAtLeast(1)).coerceIn(0f, 1f),
        label = "symptomProgress"
    )

    TeleHealthScaffold(
        title = "Symptom Checker",
        subtitle = "Guided clinical triage",
        currentRoute = "symptoms",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Progress & Step Counter
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (result != null) "Assessment Guidance" else "Step ${vm.step + 1} of ${vm.totalSteps}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (vm.selected.isNotEmpty() && result == null) {
                        Text(
                            text = "${vm.selected.size} selected",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                    strokeCap = StrokeCap.Round,
                    trackColor = tokens.surfaceSecondary
                )
            }

            // Medical Disclaimer Banner
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.warningContainer,
                border = BorderStroke(1.dp, tokens.warning.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = tokens.warning,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = SymptomEngine.DISCLAIMER,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            when {
                result != null -> {
                    AssessmentResultCard(
                        result = result,
                        onRestart = { search = ""; vm.restart() },
                        onFindDoctor = { navController.navigate("care") },
                        onOpenSos = { navController.navigate("sos") }
                    )
                }

                question != null -> {
                    SectionCard(
                        title = question.question,
                        subtitle = "Select the option that best matches your symptoms"
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            question.options.forEach { option ->
                                val isSelected = vm.answers[question.id] == option.id
                                SelectableOptionCard(
                                    label = option.label,
                                    selected = isSelected,
                                    onClick = { vm.answer(question.id, option.id) }
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        NavigationButtons(vm, nextEnabled = vm.answers[question.id] != null)
                    }
                }

                else -> {
                    TeleHealthSearchBar(
                        query = search,
                        onQueryChange = { search = it },
                        placeholder = "Search symptoms (e.g., fever, cough, headache)…"
                    )

                    val filteredSymptoms = remember(search) {
                        val term = search.trim()
                        if (term.isBlank()) SymptomEngine.symptoms
                        else SymptomEngine.symptoms.filter { it.label.contains(term, ignoreCase = true) }
                    }

                    SectionCard(
                        title = "What symptoms are you experiencing?",
                        subtitle = "Select one or more symptoms to begin your guided check"
                    ) {
                        if (filteredSymptoms.isEmpty()) {
                            EmptyState("No symptoms match \"$search\".", icon = Icons.Rounded.HealthAndSafety)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                filteredSymptoms.forEach { symptom ->
                                    SelectableOptionCard(
                                        label = symptom.label,
                                        selected = symptom.id in vm.selected,
                                        onClick = { vm.toggle(symptom.id) }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        NavigationButtons(vm, nextEnabled = vm.selected.isNotEmpty())
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableOptionCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tokens = TeleHealthThemeTokens.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) tokens.primarySoft else tokens.surfaceSecondary,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(end = 10.dp)
            )
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (selected) "Selected" else "Not selected",
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun NavigationButtons(vm: SymptomCheckerViewModel, nextEnabled: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (vm.step > 0) {
            SecondaryButton(
                text = "Previous",
                onClick = { vm.back() },
                modifier = Modifier.weight(1f)
            )
        }
        PrimaryButton(
            text = if (vm.step == vm.totalSteps - 2) "View Guidance" else "Next",
            onClick = { vm.next() },
            modifier = Modifier.weight(1f),
            enabled = nextEnabled
        )
    }
}

@Composable
private fun AssessmentResultCard(
    result: SymptomEngine.Assessment,
    onRestart: () -> Unit,
    onFindDoctor: () -> Unit,
    onOpenSos: () -> Unit
) {
    val tokens = TeleHealthThemeTokens.colors
    val urgencyColor = when (result.urgency) {
        SymptomEngine.Urgency.EMERGENCY -> tokens.error
        SymptomEngine.Urgency.URGENT -> tokens.warning
        SymptomEngine.Urgency.ROUTINE -> MaterialTheme.colorScheme.primary
        SymptomEngine.Urgency.SELF_CARE -> tokens.success
    }

    SectionCard(
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Assessment Guidance", style = MaterialTheme.typography.titleLarge)
            StatusBadge(text = result.urgency.label, color = urgencyColor)
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = urgencyColor.copy(alpha = 0.11f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = if (result.urgency == SymptomEngine.Urgency.EMERGENCY) {
                        Icons.Rounded.WarningAmber
                    } else {
                        Icons.Rounded.HealthAndSafety
                    },
                    contentDescription = null,
                    tint = urgencyColor,
                    modifier = Modifier.size(24.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Recommended Next Steps",
                        style = MaterialTheme.typography.labelLarge,
                        color = urgencyColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = result.action,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Why this guidance was suggested", style = MaterialTheme.typography.titleSmall)
            Text(
                text = result.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            result.matchedRules.forEach { rule ->
                Text(
                    text = "• $rule",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Text(
            text = "Important: ${SymptomEngine.DISCLAIMER}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (result.urgency == SymptomEngine.Urgency.EMERGENCY) {
            PrimaryButton(
                text = "Open Emergency SOS",
                onClick = onOpenSos,
                icon = Icons.Rounded.Sos,
                containerColor = tokens.error
            )
        } else {
            PrimaryButton(
                text = "Consult a Doctor",
                onClick = onFindDoctor,
                icon = Icons.Rounded.MedicalServices
            )
        }
        SecondaryButton(
            text = "Start New Check",
            onClick = onRestart,
            icon = Icons.Rounded.Refresh
        )
    }
}
