package com.example.vocabvault

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val numericNoteDate = Regex("""(?<![\d/])(\d{1,2})/(\d{1,2})/(\d{4}|\d{2})(?![\d/\-])""")

private fun numericDate(match: MatchResult, dayFirst: Boolean): LocalDate? {
    val (a, b, y) = match.destructured
    val year = y.toIntOrNull()?.let { if (y.length == 2) 2000 + it else it } ?: return null
    val first = a.toIntOrNull() ?: return null
    val second = b.toIntOrNull() ?: return null
    return runCatching {
        LocalDate.of(year, if (dayFirst) second else first, if (dayFirst) first else second)
    }.getOrNull()
}

// Keep ISO in Room. Correct a swapped day/month only when the transcription supports it.
internal fun extractedNoteDate(value: String, transcription: String): String? {
    val raw = value.trim()
    val explicitMonthFirst = Regex("""MM[/.-]DD[/.-]YY""", RegexOption.IGNORE_CASE).containsMatchIn(transcription) &&
        !Regex("""DD[/.-]MM[/.-]YY""", RegexOption.IGNORE_CASE).containsMatchIn(transcription)
    numericNoteDate.matchEntire(raw)?.let { return numericDate(it, dayFirst = !explicitMonthFirst)?.toString() }
    val iso = validDate(raw)?.let { LocalDate.parse(it) } ?: return null
    if (explicitMonthFirst) return iso.toString()
    val corrections = numericNoteDate.findAll(transcription).mapNotNull { match ->
        val dayFirst = numericDate(match, true) ?: return@mapNotNull null
        val monthFirst = numericDate(match, false)
        dayFirst.takeIf { iso == dayFirst || iso == monthFirst }
    }.distinct().toList()
    return when (corrections.size) {
        0 -> iso.toString()
        1 -> corrections.first().toString()
        else -> null
    }
}

internal fun displayNoteDate(value: String): String =
    runCatching { LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)) }
        .getOrDefault(value)
