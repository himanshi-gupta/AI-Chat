package com.example.vocabvault

data class QuizQuestion(
    val id: Int,
    val questionText: String,
    val options: List<String>,
    val correctIndex: Int,
    val prizeAmount: String,
    val explanation: String
)

object FakeQuizData {

    val prizeLadder = listOf(
        "₹1,000",
        "₹2,000",
        "₹3,000",
        "₹5,000",
        "₹10,000",       // First Padao (index 4)
        "₹20,000",
        "₹40,000",
        "₹80,000",
        "₹1,60,000",
        "₹3,20,000",     // Second Padao (index 9)
        "₹6,40,000",
        "₹12,50,000",
        "₹25,00,000",
        "₹50,00,000",
        "₹1,00,00,000",  // Crorepati (index 14)
        "₹7,00,00,000"   // Jackpot (index 15)
    )

    val safeMilestones = listOf(4, 9)

    val sampleQuestions = listOf(

        // Day 1: What an LLM really is

        QuizQuestion(
            id = 1,
            questionText = "What is the basic unit of text processed by a Large Language Model?",
            options = listOf(
                "Sentence",
                "Token",
                "Paragraph",
                "Word"
            ),
            correctIndex = 1,
            prizeAmount = "₹1,000",
            explanation = "LLMs process tokens, which can represent words, parts of words, punctuation or other text units."
        ),

        QuizQuestion(
            id = 2,
            questionText = "What is the process of using a trained AI model to generate a response called?",
            options = listOf(
                "Tokenization",
                "Fine-tuning",
                "Training",
                "Inference"
            ),
            correctIndex = 3,
            prizeAmount = "₹2,000",
            explanation = "Inference is the process of using a trained model to make predictions or generate responses."
        ),

        QuizQuestion(
            id = 3,
            questionText = "What does the context window of an LLM represent?",
            options = listOf(
                "The amount of tokenized information the model can process within its context",
                "The maximum number of users accessing the model",
                "The time taken to generate a response",
                "The number of parameters in the model"
            ),
            correctIndex = 0,
            prizeAmount = "₹3,000",
            explanation = "The context window determines how much tokenized information the model can consider within a request."
        ),

        // Day 2: Make it stream

        QuizQuestion(
            id = 4,
            questionText = "What is the primary user experience benefit of streaming an AI response?",
            options = listOf(
                "It eliminates hallucinations",
                "It reduces the number of generated tokens",
                "Users can start reading before the entire response is generated",
                "It increases the model's context window"
            ),
            correctIndex = 2,
            prizeAmount = "₹5,000",
            explanation = "Streaming delivers partial responses as they become available, improving perceived responsiveness."
        ),

        QuizQuestion(
            id = 5,
            questionText = "What does Time to First Token (TTFT) measure?",
            options = listOf(
                "The time required to tokenize the input",
                "The time between sending a request and receiving the first generated token",
                "The time required to generate the entire response",
                "The average time between consecutive tokens"
            ),
            correctIndex = 1,
            prizeAmount = "₹10,000",
            explanation = "TTFT measures how quickly the model begins responding after a request is initiated."
        ),

        // Day 3: Control the randomness

        QuizQuestion(
            id = 6,
            questionText = "What generally happens when the temperature of an LLM is increased?",
            options = listOf(
                "The context window becomes larger",
                "The model generates responses faster",
                "The highest-scoring token is always selected",
                "Lower-scoring tokens get a greater chance of being selected"
            ),
            correctIndex = 3,
            prizeAmount = "₹20,000",
            explanation = "Higher temperature flattens the probability distribution, increasing the chances of selecting less probable tokens."
        ),

        QuizQuestion(
            id = 7,
            questionText = "If Top-K is set to 1, which token is eligible for selection?",
            options = listOf(
                "Only the highest-scoring token",
                "Only the lowest-scoring token",
                "Any randomly selected token",
                "All tokens with a probability above 1%"
            ),
            correctIndex = 0,
            prizeAmount = "₹40,000",
            explanation = "Top-K restricts sampling to the K highest-ranked candidates. With K equal to 1, only the highest-ranked token remains eligible."
        ),

        QuizQuestion(
            id = 8,
            questionText = "Four tokens have probabilities of 45%, 30%, 15% and 10%. If Top-P is 0.8, how many tokens remain eligible?",
            options = listOf(
                "1",
                "2",
                "3",
                "4"
            ),
            correctIndex = 2,
            prizeAmount = "₹80,000",
            explanation = "The cumulative probability of the first two tokens is 75%. Adding the third reaches 90%, crossing the 80% threshold."
        ),

        // Day 4: Steer the model

        QuizQuestion(
            id = 9,
            questionText = "Which technique is most appropriate for instructing an AI to consistently behave like a sarcastic senior Android developer?",
            options = listOf(
                "Increasing the context window",
                "Providing a system instruction",
                "Reducing Top-K to 1",
                "Enabling response streaming"
            ),
            correctIndex = 1,
            prizeAmount = "₹1,60,000",
            explanation = "System instructions guide the model's role, behaviour, tone and response constraints across interactions."
        ),

        QuizQuestion(
            id = 10,
            questionText = "You provide an AI with two examples of Kotlin code and their expected roasts before asking it to roast new code. What is this technique called?",
            options = listOf(
                "Zero-shot prompting",
                "Fine-tuning",
                "Token sampling",
                "Few-shot prompting"
            ),
            correctIndex = 3,
            prizeAmount = "₹3,20,000",
            explanation = "Few-shot prompting provides examples within the prompt to demonstrate the expected behaviour or output format without retraining the model."
        ),

        // Day 5: Give your chat a memory

        QuizQuestion(
            id = 11,
            questionText = "How does a multi-turn AI interviewer remember a candidate's previous answers?",
            options = listOf(
                "By permanently updating the model's weights",
                "By increasing the temperature",
                "By including relevant conversation history in subsequent requests",
                "By generating a new API key for every answer"
            ),
            correctIndex = 2,
            prizeAmount = "₹6,40,000",
            explanation = "Multi-turn conversations preserve context by including relevant previous messages when generating subsequent responses."
        ),

        QuizQuestion(
            id = 12,
            questionText = "What is the trade-off when an AI chat application sends only the last three conversation turns instead of the complete history?",
            options = listOf(
                "Lower token consumption but potential loss of earlier context",
                "Higher token consumption and better memory",
                "Lower temperature and more accurate responses",
                "Unlimited context with no additional cost"
            ),
            correctIndex = 0,
            prizeAmount = "₹12,50,000",
            explanation = "Trimming conversation history reduces input token consumption but may cause the model to lose important information from earlier messages."
        ),

        // Day 6: Reliable output

        QuizQuestion(
            id = 13,
            questionText = "Which approach is most suitable for generating AI quiz questions that can be deserialized into Kotlin data classes?",
            options = listOf(
                "Increasing the temperature",
                "Requesting structured output using a JSON schema",
                "Enabling response streaming",
                "Using a larger context window"
            ),
            correctIndex = 1,
            prizeAmount = "₹25,00,000",
            explanation = "Structured output with a JSON schema constrains the response structure, making it easier to deserialize into predefined Kotlin data classes."
        ),

        QuizQuestion(
            id = 14,
            questionText = "An AI generates valid JSON containing four quiz options but sets correctIndex to 5. What should the application do?",
            options = listOf(
                "Accept the response because the JSON is valid",
                "Increase the temperature and display the question",
                "Automatically set correctIndex to 0",
                "Reject the question through application-level validation"
            ),
            correctIndex = 3,
            prizeAmount = "₹50,00,000",
            explanation = "Valid JSON does not guarantee valid application data. For four options, correctIndex must be between 0 and 3."
        ),

        QuizQuestion(
            id = 15,
            questionText = "An AI-generated quiz response successfully matches its JSON schema. What does this guarantee?",
            options = listOf(
                "Every answer is factually correct",
                "The model has not hallucinated",
                "The response conforms to the schema's structural constraints, but factual accuracy still requires verification",
                "The response will be identical for every subsequent request"
            ),
            correctIndex = 2,
            prizeAmount = "₹1,00,00,000",
            explanation = "A JSON schema constrains the structure and supported data requirements of a response, but it cannot guarantee factual correctness. AI-generated answers still require verification."
        ),

        QuizQuestion(
            id = 16,
            questionText = "If temperature is set to 2.0, Top-K is set to 1, and Top-P is set to 1.0, which token will the model select?",
            options = listOf(
                "Any token from the vocabulary",
                "A random token with a low probability",
                "Only the highest-scoring token",
                "All tokens with equal probability"
            ),
            correctIndex = 2,
            prizeAmount = "₹7,00,00,000",
            explanation = "Even with a high temperature and Top-P of 1.0, Top-K restricts the candidate pool to only one token. Therefore, only the highest-scoring token can be selected."
        ),

        // Backup Question 17 for Swap Lifeline
        QuizQuestion(
            id = 17,
            questionText = "In Jetpack Compose with Firebase AI, which function is used to estimate prompt token usage before sending a full generation request?",
            options = listOf(
                "model.countTokens(prompt)",
                "model.estimateLength(prompt)",
                "model.calculateSize(prompt)",
                "model.tokenizePrompt(prompt)"
            ),
            correctIndex = 0,
            prizeAmount = "₹7,00,00,000",
            explanation = "model.countTokens(prompt) returns a CountTokensResponse containing totalTokens to calculate token consumption upfront."
        )
    )
}
