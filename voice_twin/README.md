# Voice Twin local — laboratory

Experimental PC-side adapter for the user's own voice only. It has no network API and is not connected to the Android call transport. It records only during an explicit local enrollment, encrypts the embedding, and previews approved text. No arbitrary reference-file import, unattended response or voice authentication.

## Setup
Use a dedicated Python environment and follow the official OpenVoice V2 and MeloTTS setup:
- https://github.com/myshell-ai/OpenVoice
- https://github.com/myshell-ai/MeloTTS

Install compatible versions of PyTorch, OpenVoice, MeloTTS, NumPy, SoundDevice, SoundFile, Cryptography and PortAudio. Obtain the official V2 converter, base-speaker embeddings and base TTS weights. Pin verified upstream revisions and review each model and dependency license before distribution; no weights are included. Upstream components may download models during their first preparation; pre-cache them, then disconnect/block network and validate the run offline. The lab has no explicit network client, but upstream dependencies have not been traffic-audited.

Expected candidate languages: English, Spanish, French, Chinese, Japanese, Korean. The actual engine, checkpoint and language must be validated; this is not coverage of all 30 MT languages.

```sh
cd voice_twin
python voice_lab.py --profile my-voice.profile --checkpoints /path/to/checkpoints_v2 enroll
python voice_lab.py --profile my-voice.profile --checkpoints /path/to/checkpoints_v2 preview --language en
python voice_lab.py --profile my-voice.profile revoke
```

The first command requires explicit own-voice consent, prompts and approximately 48 seconds of microphone recording. RMS/activity/clipping checks are heuristics, not identity or single-speaker verification. Use a private quiet room. It stores a password-encrypted AES-GCM profile, not the reference WAV by default. Temporary audio and intermediate assets are deleted best-effort; do not treat this as guaranteed secure erasure. On Windows, restrict profile directory ACLs as well.

The preview requires the password, model fingerprint match, exact text confirmation and a supported language. Keeps the upstream watermark argument; no audio is transmitted to the other party. In the future use a verified Android runtime or a separately consented private synthesis service, with VoiceApprovalGate, explicit disclosure and owned TX integration. Do not use for impersonation, financial commitments, credentials or identity verification.

Only vault tests can run without the heavyweight model dependencies. Synthesis quality, portability and offline behavior remain unverified.

## Android private-server bridge (experimental)
After enrolling your own voice, run `python private_voice.py --profile my-voice.profile --checkpoints /path/to/checkpoints_v2`. Supply a fresh token generated locally with `python -c 'import secrets; print(secrets.token_urlsafe(32))'`. The service binds to loopback; expose only through a private authenticated network and a TLS reverse proxy with a trusted certificate. Do not expose the HTTP port, log requests or share the token. Pre-cache upstream model weights before disabling external network access. The Android VoIP dialog accepts the HTTPS origin and token per approved message (ES/EN only). It sends the exact disclosed text and language, not voice references, credentials or conversation history. The profile remains on your computer. Stop the service to revoke its use; delete the profile to retire it. The server holds a decrypted embedding in RAM until it exits; if synthesis has already started, Android cancellation cannot guarantee termination of that server-side operation. No automatic reply or cloud fallback. The adapter and device transport have not been end-to-end tested. Use only your own voice with disclosure, not voice authentication or sensitive communications.

0.4: private bridge now accepts six candidate tags EN/ES/FR/ZH-Hans/JA/KO (maps zh-Hans to the existing zh profile model). Explicit localized disclosure is required. Model availability and audio quality must be validated independently; native PocketTTS remains English-only.
