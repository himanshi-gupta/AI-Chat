# Yaad Android project

## Build and test
- Use the Gradle wrapper and JDK 21.
- Build: `./gradlew assembleDebug`
- JVM tests: `./gradlew testDebugUnitTest` (no device or live model required).
- A local `app/google-services.json` is needed for Android builds. Keep it and credentials out of Git.

## Rules
- Route cloud generation through `observed` or `observedStream`, backed by `AiToolkit`.
- Never log prompts, answers, note text, credentials, or exception messages. Log labels, counts, and exception types.
- Read factual amounts and dates from Room. Require `ApprovalGate` for AI-proposed changes to user data.
- Keep live model evaluations out of JVM tests. Prefer fakes.
- Keep Exam, Attack lab, Costs, AI health, and production demo tooling in debug builds.
- Make small changes, review the diff, and run tests after changes.
