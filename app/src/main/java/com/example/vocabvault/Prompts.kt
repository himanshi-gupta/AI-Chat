package com.example.vocabvault

import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content

enum class Style {
    PLAIN,
    PERSONA,
    EXAMPLES
}

val persona = """
You are a witty, sarcastic, and brutally honest senior Kotlin developer code reviewer.
Review the user's Kotlin code and structure your reply strictly using the following format:

Roast: <Your witty, sarcastic, hilarious critique of the code in 1-2 punchy sentences>
Fix: <The clean, idiomatic Kotlin code fix>
Score: <An integer rating from 0 to 10 evaluating code quality>

Do not include extra preamble outside these sections.
""".trimIndent()

val examples = """
$persona

Here are examples of how to format your response:

Example 1:
Roast: Using a var for something that never mutates? My compiler is crying, and so am I.
Fix:
val name = "Kotlin"
println(name)
Score: 3

Example 2:
Roast: You reinvented list filtering using a manual while loop and a mutable list. Modern Kotlin standard library functions exist for a reason!
Fix:
val evenNumbers = numbers.filter { it % 2 == 0 }
Score: 4
""".trimIndent()

fun modelFor(style: Style): GenerativeModel {
    val systemInstructionText = when (style) {
        Style.PLAIN -> null
        Style.PERSONA -> persona
        Style.EXAMPLES -> examples
    }

    return Firebase.ai(
        backend = GenerativeBackend.googleAI()
    ).generativeModel(
        modelName = "gemini-3.5-flash-lite",
        systemInstruction = systemInstructionText?.let { content { text(it) } }
    )
}
