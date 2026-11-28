package com.jetbase.telehealth.data

/**
 * Transparent, rule-based triage guidance. This is not a diagnosis and never replaces
 * assessment by a qualified clinician.
 */
object SymptomEngine {
    const val DISCLAIMER =
        "This guided checker provides general information only. It is not a diagnosis and does not replace professional medical advice."

    data class Option(val id: String, val label: String)

    enum class Urgency(val label: String) {
        EMERGENCY("Emergency"),
        URGENT("Urgent care"),
        ROUTINE("Routine appointment"),
        SELF_CARE("Self-care")
    }

    data class FollowUp(val id: String, val question: String, val options: List<Option>)

    data class Assessment(
        val urgency: Urgency,
        val reason: String,
        val action: String,
        val matchedRules: List<String>
    )

    val symptoms: List<Option> = listOf(
        Option("chest_pain", "Chest pain or pressure"),
        Option("breathing_difficulty", "Difficulty breathing"),
        Option("stroke_symptoms", "Face drooping, arm weakness or speech difficulty"),
        Option("severe_bleeding", "Uncontrolled bleeding"),
        Option("severe_allergic_reaction", "Swelling of face/throat or severe allergic reaction"),
        Option("loss_of_consciousness", "Fainting or loss of consciousness"),
        Option("suicidal_thoughts", "Thoughts of harming yourself"),
        Option("fever", "Fever"),
        Option("cough", "Cough"),
        Option("sore_throat", "Sore throat"),
        Option("headache", "Headache"),
        Option("stomach_pain", "Stomach pain"),
        Option("vomiting", "Vomiting"),
        Option("diarrhea", "Diarrhea"),
        Option("fatigue", "Unusual fatigue"),
        Option("rash", "Skin rash"),
        Option("urinary_symptoms", "Pain or burning when urinating")
    )

    private val emergencySymptoms: Set<String> = setOf(
        "chest_pain", "breathing_difficulty", "stroke_symptoms", "severe_bleeding",
        "severe_allergic_reaction", "loss_of_consciousness", "suicidal_thoughts"
    )

    private val durationOptions = listOf(
        Option("less_than_24h", "Less than 24 hours"),
        Option("1_to_3_days", "1–3 days"),
        Option("more_than_3_days", "More than 3 days")
    )
    private val severityOptions = listOf(
        Option("mild", "Mild"),
        Option("moderate", "Moderate"),
        Option("severe", "Severe")
    )
    private val yesNoOptions = listOf(Option("yes", "Yes"), Option("no", "No"))
    private val temperatureOptions = listOf(
        Option("below_38", "Below 38 °C"),
        Option("38_to_39", "38–39 °C"),
        Option("above_39", "Above 39 °C"),
        Option("unknown", "Not measured")
    )

    fun followUpsFor(selected: Set<String>): List<FollowUp> {
        val questions = mutableListOf<FollowUp>()
        questions += FollowUp("duration", "How long have you had these symptoms?", durationOptions)
        questions += FollowUp("severity", "How severe are the symptoms overall?", severityOptions)
        if (selected.contains("fever")) {
            questions += FollowUp("temperature", "What is the highest temperature you measured?", temperatureOptions)
        }
        if (selected.intersect(setOf("vomiting", "diarrhea")).isNotEmpty()) {
            questions += FollowUp("dehydration", "Are you unable to keep fluids down or showing signs of dehydration?", yesNoOptions)
        }
        if (selected.contains("headache")) {
            questions += FollowUp("sudden_headache", "Was the headache sudden and extremely severe?", yesNoOptions)
        }
        return questions
    }

    fun assess(selected: Set<String>, answers: Map<String, String>): Assessment {
        val rules = mutableListOf<String>()
        val matchedEmergency = selected.intersect(emergencySymptoms)

        if (matchedEmergency.isNotEmpty()) {
            rules += "Emergency warning sign selected: ${matchedEmergency.joinToString(", ") { labelFor(it) }}."
            return Assessment(
                urgency = Urgency.EMERGENCY,
                reason = rules.joinToString(" "),
                action = "Call your local emergency number or go to the nearest emergency department immediately. Do not wait for an app consultation.",
                matchedRules = rules
            )
        }

        if (answers["sudden_headache"] == "yes") {
            rules += "A sudden, extremely severe headache can indicate a medical emergency."
            return Assessment(
                urgency = Urgency.EMERGENCY,
                reason = rules.joinToString(" "),
                action = "Call your local emergency number or go to the nearest emergency department immediately.",
                matchedRules = rules
            )
        }

        if (answers["severity"] == "severe") {
            rules += "Symptoms were reported as severe."
        }
        if (answers["temperature"] == "above_39") {
            rules += "Temperature above 39 °C was reported."
        }
        if (answers["dehydration"] == "yes") {
            rules += "Possible dehydration was reported."
        }
        if (answers["duration"] == "more_than_3_days") {
            rules += "Symptoms have lasted more than 3 days."
        }

        val urgent = answers["severity"] == "severe" || answers["temperature"] == "above_39" ||
            answers["dehydration"] == "yes"
        if (urgent) {
            return Assessment(
                urgency = Urgency.URGENT,
                reason = if (rules.isEmpty()) "Your answers indicate symptoms that may need prompt review." else rules.joinToString(" "),
                action = "Contact a doctor today or visit an urgent care clinic. If symptoms worsen, seek emergency care.",
                matchedRules = rules
            )
        }

        if (selected.isNotEmpty() && answers["duration"] == "more_than_3_days") {
            return Assessment(
                urgency = Urgency.ROUTINE,
                reason = rules.joinToString(" "),
                action = "Book a routine appointment with a doctor within the next few days.",
                matchedRules = rules
            )
        }

        if (selected.isEmpty()) {
            return Assessment(
                urgency = Urgency.SELF_CARE,
                reason = "No symptoms were selected.",
                action = "No assessment can be made without symptoms. Select symptoms to receive general guidance.",
                matchedRules = rules
            )
        }

        rules += "No emergency warning signs were selected and symptoms are not reported as severe."
        return Assessment(
            urgency = Urgency.SELF_CARE,
            reason = rules.joinToString(" "),
            action = "Rest, stay hydrated and monitor your symptoms. Book an appointment if symptoms persist or worsen.",
            matchedRules = rules
        )
    }

    private fun labelFor(id: String): String = symptoms.firstOrNull { it.id == id }?.label ?: id
}
