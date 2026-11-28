package com.jetbase.telehealth.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.jetbase.telehealth.data.SymptomEngine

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
    val question = vm.currentQuestion()
    val result = vm.result
    MainScaffold(title = "Symptom checker", subtitle = "Guided triage, not a diagnosis", currentRoute = "symptoms",
        navController = navController) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            LinearProgressIndicator(progress = { (vm.step + 1f) / vm.totalSteps }, modifier = Modifier.fillMaxWidth())
            Text(SymptomEngine.DISCLAIMER, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)

            when {
                result != null -> ResultCard(result, onRestart = { vm.restart() }, onBook = { navController.navigate("care") })
                question != null -> {
                    SectionCard(title = "Question ${vm.step} of ${vm.totalSteps - 1}") {
                        Text(question.question, style = MaterialTheme.typography.titleMedium)
                        question.options.forEach { option ->
                            FilterChip(
                                selected = vm.answers[question.id] == option.id,
                                onClick = { vm.answer(question.id, option.id) },
                                label = { Text(option.label) }
                            )
                        }
                        NavigationButtons(vm, nextEnabled = vm.answers[question.id] != null)
                    }
                }
                else -> {
                    SectionCard(title = "Step 1: select symptoms") {
                        Text("Select all that apply, then answer a few short questions.", style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SymptomEngine.symptoms.take(8).forEach { symptom ->
                                FilterChip(selected = symptom.id in vm.selected,
                                    onClick = { vm.toggle(symptom.id) }, label = { Text(symptom.label) })
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SymptomEngine.symptoms.drop(8).forEach { symptom ->
                                FilterChip(selected = symptom.id in vm.selected,
                                    onClick = { vm.toggle(symptom.id) }, label = { Text(symptom.label) })
                            }
                        }
                        NavigationButtons(vm, nextEnabled = vm.selected.isNotEmpty())
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigationButtons(vm: SymptomCheckerViewModel, nextEnabled: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vm.step > 0) SecondaryButton("Back", { vm.back() }, Modifier.weight(1f))
        PrimaryButton(if (vm.step == vm.totalSteps - 2) "See guidance" else "Next",
            { vm.next() }, Modifier.weight(1f), enabled = nextEnabled)
    }
}

@Composable
private fun ResultCard(result: SymptomEngine.Assessment, onRestart: () -> Unit, onBook: () -> Unit) {
    val color = when (result.urgency) {
        SymptomEngine.Urgency.EMERGENCY -> MaterialTheme.colorScheme.error
        SymptomEngine.Urgency.URGENT -> androidx.compose.ui.graphics.Color(0xFFC25E00)
        SymptomEngine.Urgency.ROUTINE -> MaterialTheme.colorScheme.primary
        SymptomEngine.Urgency.SELF_CARE -> androidx.compose.ui.graphics.Color(0xFF2E9E63)
    }
    SectionCard(title = "Urgency: ${result.urgency.label}") {
        StatusChip(result.urgency.label, color)
        Text(result.action, style = MaterialTheme.typography.titleMedium, color = color)
        Text(result.reason, style = MaterialTheme.typography.bodyMedium)
        if (result.matchedRules.isNotEmpty()) {
            Text("Why this guidance was chosen:", style = MaterialTheme.typography.bodySmall)
            result.matchedRules.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        }
        Text(SymptomEngine.DISCLAIMER, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Start over", onRestart, Modifier.weight(1f))
            if (result.urgency != SymptomEngine.Urgency.EMERGENCY) PrimaryButton("Find a doctor", onBook, Modifier.weight(1f))
        }
    }
}
