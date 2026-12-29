# Yaad live voice

This is a single-phone development server. Run one worker. Use a private test notebook and stop the tunnel after testing. Agora and its providers may charge for usage. Enable Conversational AI in your Agora project and confirm that the configured STT, LLM and TTS providers are available in your region. The sample uses English speech recognition.

## Start locally

From the project root, run these commands on a new checkout. Skip the environment setup if already installed.

```sh
cd voice-server
python3 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
cp -n .env.example .env.local
chmod 600 .env.local
```

In a separate terminal, expose port 8000 using your HTTPS tunnel. For example, with cloudflared installed, run

```sh
cloudflared tunnel --url http://127.0.0.1:8000
```

Set AGORA_APP_ID and AGORA_APP_CERTIFICATE in .env.local using the Agora console. Set PUBLIC_BASE_URL to the HTTPS tunnel origin. Update it and restart the server whenever the tunnel URL changes. Set PHONE_KEY to a random value if empty. Generate one with `openssl rand -hex 24`. Keep the file private.

```sh
.venv/bin/python -m unittest
.venv/bin/python -m uvicorn app.main:app --host 127.0.0.1 --port 8000 --no-access-log
```

Build and install the debug app after setting PUBLIC_BASE_URL and PHONE_KEY. Rebuild whenever either value changes. Use a URL-safe phone key (letters, digits, underscores and hyphens). Keep the debug APK private because the key can be extracted. Release builds disable live voice. Open Talk → Live · Agora → Start live voice and grant microphone access. Audio uses RTC. The server receives tool callbacks and the phone polls for work. The phone returns matching note passages or open tasks and requires approval for writes. End the session before switching servers.

## Check a session

1. Ask about a saved bill. Ask a follow-up without tapping again.
2. Interrupt a long answer by speaking.
3. Request a task and decline. Verify the task list is unchanged.
4. Request a reminder and approve. Check Assistant reminders. Android notification permission is needed for delivery.
5. Leave a request unanswered for 50 seconds. Check that its approval disappears. Background the app and verify the microphone stops.

If the phone loses connectivity after approval, check the actual task or reminder before retrying. End and reconnect before token expiry. The bridge uses an in-memory session, one shared phone key and a separate random callback key per session. For production, add per-user authentication, rate limits and token renewal.

The server adapter and settings are adapted from [Agora's Android quickstart v2](https://github.com/AgoraIO-Conversational-AI/agent-quickstart-android/tree/v2/server). See license.md.
