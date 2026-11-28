package com.jetbase.telehealth.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit tests for the rule-based triage engine. */
class SymptomEngineTest {

    @Test
    fun followUpsFor_emptySelectionHasOnlyBaseQuestions() {
        val ids = SymptomEngine.followUpsFor(emptySet()).map { it.id }
        assertEquals(listOf("duration", "severity"), ids)
    }

    @Test
    fun followUpsFor_baseQuestionsPresentForAnySelection() {
        val questions = SymptomEngine.followUpsFor(setOf("rash", "cough"))
        assertEquals(listOf("duration", "severity"), questions.map { it.id })
        assertTrue(questions.all { it.question.isNotBlank() })
        assertTrue(questions.all { it.options.isNotEmpty() })
    }

    @Test
    fun followUpsFor_feverAddsTemperatureQuestion() {
        val ids = SymptomEngine.followUpsFor(setOf("fever")).map { it.id }
        assertEquals(listOf("duration", "severity", "temperature"), ids)
    }

    @Test
    fun followUpsFor_vomitingOrDiarrheaAddsDehydrationQuestion() {
        assertEquals(
            listOf("duration", "severity", "dehydration"),
            SymptomEngine.followUpsFor(setOf("vomiting")).map { it.id }
        )
        assertEquals(
            listOf("duration", "severity", "dehydration"),
            SymptomEngine.followUpsFor(setOf("diarrhea")).map { it.id }
        )
    }

    @Test
    fun followUpsFor_vomitingAndDiarrheaAddDehydrationOnlyOnce() {
        val ids = SymptomEngine.followUpsFor(setOf("vomiting", "diarrhea")).map { it.id }
        assertEquals(listOf("duration", "severity", "dehydration"), ids)
        assertEquals(1, ids.count { it == "dehydration" })
    }

    @Test
    fun followUpsFor_headacheAddsSuddenHeadacheQuestion() {
        val ids = SymptomEngine.followUpsFor(setOf("headache")).map { it.id }
        assertEquals(listOf("duration", "severity", "sudden_headache"), ids)
    }

    @Test
    fun followUpsFor_combinedSelectionHasExpectedQuestionsWithoutDuplicates() {
        val ids = SymptomEngine.followUpsFor(
            setOf("fever", "vomiting", "diarrhea", "headache", "cough")
        ).map { it.id }

        assertEquals(
            listOf("duration", "severity", "temperature", "dehydration", "sudden_headache"),
            ids
        )
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(1, ids.count { it == "duration" })
        assertEquals(1, ids.count { it == "severity" })
    }

    @Test
    fun assess_emergencySymptomOverridesOtherAnswers() {
        val result = SymptomEngine.assess(
            selected = setOf("chest_pain", "fever"),
            answers = mapOf(
                "severity" to "severe",
                "temperature" to "above_39",
                "duration" to "more_than_3_days"
            )
        )

        assertEquals(SymptomEngine.Urgency.EMERGENCY, result.urgency)
        assertTrue(result.reason.contains("Chest pain or pressure"))
        assertTrue(result.matchedRules.isNotEmpty())
    }

    @Test
    fun assess_allEmergencyWarningSignsTriggerEmergency() {
        val emergencyIds = listOf(
            "chest_pain",
            "breathing_difficulty",
            "stroke_symptoms",
            "severe_bleeding",
            "severe_allergic_reaction",
            "loss_of_consciousness",
            "suicidal_thoughts"
        )
        emergencyIds.forEach { id ->
            val result = SymptomEngine.assess(setOf(id), emptyMap())
            assertEquals("Expected emergency for $id", SymptomEngine.Urgency.EMERGENCY, result.urgency)
            assertTrue("Expected matched rule for $id", result.matchedRules.isNotEmpty())
        }
    }

    @Test
    fun assess_suddenHeadacheIsEmergency() {
        val result = SymptomEngine.assess(
            selected = setOf("headache"),
            answers = mapOf("sudden_headache" to "yes", "severity" to "mild")
        )

        assertEquals(SymptomEngine.Urgency.EMERGENCY, result.urgency)
        assertTrue(result.reason.contains("headache", ignoreCase = true))
        assertTrue(result.matchedRules.isNotEmpty())
        assertTrue(result.action.contains("emergency number", ignoreCase = true))
    }

    @Test
    fun assess_severeSymptomsAreUrgent() {
        val result = SymptomEngine.assess(
            selected = setOf("fatigue"),
            answers = mapOf("severity" to "severe", "duration" to "less_than_24h")
        )

        assertEquals(SymptomEngine.Urgency.URGENT, result.urgency)
        assertTrue(result.matchedRules.any { it.contains("severe", ignoreCase = true) })
        assertTrue(result.action.contains("today", ignoreCase = true))
    }

    @Test
    fun assess_highTemperatureIsUrgent() {
        val result = SymptomEngine.assess(
            selected = setOf("fever"),
            answers = mapOf("temperature" to "above_39")
        )

        assertEquals(SymptomEngine.Urgency.URGENT, result.urgency)
        assertTrue(result.matchedRules.isNotEmpty())
        assertTrue(result.reason.contains("39"))
    }

    @Test
    fun assess_dehydrationIsUrgent() {
        val result = SymptomEngine.assess(
            selected = setOf("vomiting"),
            answers = mapOf("dehydration" to "yes")
        )

        assertEquals(SymptomEngine.Urgency.URGENT, result.urgency)
        assertTrue(result.matchedRules.any { it.contains("dehydration", ignoreCase = true) })
        assertTrue(result.action.contains("urgent care", ignoreCase = true))
    }

    @Test
    fun assess_longerThanThreeDaysIsRoutine() {
        val result = SymptomEngine.assess(
            selected = setOf("cough"),
            answers = mapOf("duration" to "more_than_3_days", "severity" to "mild")
        )

        assertEquals(SymptomEngine.Urgency.ROUTINE, result.urgency)
        assertTrue(result.matchedRules.isNotEmpty())
        assertTrue(result.action.contains("routine appointment", ignoreCase = true))
    }

    @Test
    fun assess_noSymptomsIsSelfCare() {
        val result = SymptomEngine.assess(emptySet(), emptyMap())

        assertEquals(SymptomEngine.Urgency.SELF_CARE, result.urgency)
        assertEquals("No symptoms were selected.", result.reason)
        assertTrue(result.matchedRules.isEmpty())
        assertTrue(result.action.contains("Select symptoms", ignoreCase = true))
    }

    @Test
    fun assess_mildShortSymptomsAreSelfCare() {
        val result = SymptomEngine.assess(
            selected = setOf("cough", "sore_throat"),
            answers = mapOf("duration" to "less_than_24h", "severity" to "mild")
        )

        assertEquals(SymptomEngine.Urgency.SELF_CARE, result.urgency)
        assertTrue(result.matchedRules.isNotEmpty())
        assertTrue(result.action.contains("Rest", ignoreCase = true))
    }

    @Test
    fun assess_emergencyActionContainsImmediateGuidance() {
        val result = SymptomEngine.assess(setOf("stroke_symptoms"), emptyMap())

        assertEquals(SymptomEngine.Urgency.EMERGENCY, result.urgency)
        assertTrue(result.action.contains("Call your local emergency number"))
        assertTrue(result.action.contains("emergency department", ignoreCase = true))
        assertFalse(result.action.isBlank())
    }
}
