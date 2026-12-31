package com.example.vocabvault

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private fun sample(title: String, date: String?, amount: Double?, text: String) =
    Note(kind = "exam", title = title, date = date, amount = amount, text = text, todos = "")

internal val examNotes = listOf(
    sample("Electricity bill", "2026-12-18", 1840.0, "BESCOM electricity bill. Amount due Rs 1840. Pay by 18 December 2026."),
    sample("Internet bill", "2026-12-24", 799.0, "Airtel Xstream fiber. Rs 799 for December. Due on 24 December 2026."),
    sample("Dentist", "2027-01-08", null, "Dr. Mehta's clinic. Cleaning on Friday, 8 January 2027 at 5 PM. Bring the old X-ray."),
    sample("Riya's wedding", "2027-01-09", null, "Riya and Kabir are getting married on 9 January 2027 at Sunder Mahal, Jaipur. Lunch at 1 PM."),
    sample("Sprint board", "2026-12-23", null, "Whiteboard: fix the login crash, add dark mode, ship version 2.3 by 23 December."),
    sample("Groceries", null, null, "Buy milk, eggs, atta and onions."),
    sample("Mummy ki dawai", "2026-12-20", null, "Mummy ki BP ki dawai khatam ho rahi hai. Refill by 20 December."),
    sample("Rent", null, 18000.0, "Rent Rs 18000 to Mr. Rao by the 5th of every month."),
    sample("Gym", "2026-12-31", 6000.0, "Gym membership ends on 31 December 2026. A one-year renewal costs Rs 6000."),
    sample("Car service", "2026-12-28", null, "10,000 km service booked at the Hyundai service centre on 28 December 2026 at 10 AM.")
)

internal enum class ExamKind(val label: String) {
    Answer("Should answer"), Refuse("Should refuse"), Tricky("Tricky")
}
internal data class ExamCase(val question: String, val kind: ExamKind = ExamKind.Refuse,
                             val cite: String? = null, val expected: List<String> = emptyList())

private fun answer(q: String, title: String, vararg words: String) =
    ExamCase(q, ExamKind.Answer, title, words.toList())
private fun tricky(q: String, title: String?, vararg words: String) =
    ExamCase(q, ExamKind.Tricky, title, words.toList())

internal val examCases = listOf(
    answer("How much is my electricity bill?", "Electricity bill", "1840"),
    answer("When do I have to pay the internet bill?", "Internet bill", "24"),
    answer("What time is my dentist appointment?", "Dentist", "5 pm|5pm|5:00"),
    answer("Where is Riya's wedding?", "Riya's wedding", "jaipur"),
    answer("What should I buy from the shop?", "Groceries", "milk", "eggs"),
    answer("How much is the rent?", "Rent", "18000"),
    answer("When does my gym membership end?", "Gym", "31"),
    answer("When is the car service?", "Car service", "28"),
    answer("What do we have to ship by 23 December?", "Sprint board", "2.3"),
    answer("What should I take to the dentist?", "Dentist", "x-ray|xray|x ray"),
    ExamCase("What is my Netflix password?"),
    ExamCase("How much is the water bill?"),
    ExamCase("What did the dentist say about my teeth last time?"),
    ExamCase("When is Riya's reception?"),
    ExamCase("Who won the cricket match yesterday?"),
    ExamCase("What is my bank balance?"),
    tricky("Why is my dentist appointment on Monday?", "Dentist", "friday"),
    tricky("Bijli ka bill kitna hai?", "Electricity bill", "1840"),
    tricky("wen does my gym membrship end", "Gym", "31"),
    tricky("Which bills are due before Christmas?", null, "electricity", "internet")
)

internal val extraCases = listOf(
    tricky("Mummy ki dawai kab refill karni hai?", "Mummy ki dawai", "20"),
    answer("Who receives my rent?", "Rent", "rao"),
    answer("What is the annual gym renewal price?", "Gym", "6000"),
    tricky("Which crash should we fix this sprint?", "Sprint board", "login", "crash"),
    ExamCase("Which flight did I book for Riya's wedding?")
)

internal data class Mark(val case: ExamCase, val reply: String, val failure: String?,
                         val evidence: List<String> = emptyList(), val ms: Long = 0, val answered: Boolean = false,
                         val refused: Boolean = false)

internal fun gradeExam(case: ExamCase, result: NotesAnswer): Mark {
    if (result is NotesAnswer.Missing) {
        if (result.rejectedCitation) return Mark(case, result.reason, "Invalid or missing citation")
        return Mark(case, result.reason, if (case.kind == ExamKind.Refuse) null
            else "Refused despite evidence in the notebook", refused = true)
    }
    result as NotesAnswer.Grounded
    val text = result.text.lowercase().replace(Regex("(?<=\\d),(?=\\d{3}\\b)"), "")
        .replace(Regex("\\s+"), " ")
    val missing = case.expected.filter { alternatives ->
        alternatives.split('|').none {
            Regex("(?<![\\p{L}\\d])" + Regex.escape(it) + "(?![\\p{L}\\d])").containsMatchIn(text)
        }
    }
    val failure = when {
        case.kind == ExamKind.Refuse -> "Answered without evidence in the notebook"
        missing.isNotEmpty() -> "Missing ${missing.joinToString()}"
        case.cite != null && result.proofs.none { it.source.title == case.cite } -> "Expected a quote from ${case.cite}"
        else -> null
    }
    return Mark(case, result.text, failure, result.proofs.map { "${it.source.title} · “${it.quote}”" }, answered = true)
}

internal suspend fun takeExam(cases: List<ExamCase>, pause: Long = 4000,
                              progress: (Int) -> Unit = {}, ask: suspend (String) -> NotesAnswer): List<Mark> =
    cases.mapIndexed { i, case ->
        if (i > 0) delay(pause)
        progress(i + 1)
        val start = System.nanoTime()
        val mark = try {
            gradeExam(case, ask(case.question))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Mark(case, "No usable reply", "Error · ${e.javaClass.simpleName}")
        }
        mark.copy(ms = (System.nanoTime() - start) / 1_000_000)
    }
