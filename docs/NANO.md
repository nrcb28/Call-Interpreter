# Experimental Gemini Nano integration

The default Android artifact does not depend on the experimental GenAI SDK. Build the advanced variant explicitly with `gradle -PenableNano=true :app:assembleDebug`. This selects the real adapter instead of the noNano implementation, with ML Kit Prompt API 1.0.0-beta2. SDK release, Kotlin metadata compatibility and runtime behavior have not been verified by an Android build here; the advanced artifact is experimental.

- Official API documentation: https://developers.google.com/ml-kit/genai/prompt/android/get-started
- Older beta2 setup reference: https://developer.android.google.cn/agents/skills/device-ai/ml-kit-genai-prompt-api/references/get-started
- Check availability and explicitly prepare the model before a session; network may be required for provisioning. Do not assume support from API level alone.
- Foreground Activity only, manual invocation, ES/EN initial scope, last six eligible turns; no credentials, numbers or external tools deliberately supplied.
- Generated English candidates are limited to three, screened for basic risk patterns and translated with already prepared ML Kit models. Heuristics are not a guarantee of semantic safety; review every draft.
- No automatic voice, no sending, no network AI fallback, no background invocation. Changing text/language, ending or leaving the Activity cancels pending drafts.
- The basic deterministic engine remains available when this adapter is absent, unavailable or fails. Validate build and physical device, offline inference, memory, latency and prompt injection corpus before enabling by default.
