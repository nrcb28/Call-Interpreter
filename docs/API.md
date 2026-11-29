# Private APIs v1

| Method | Path | Authorization | Purpose |
|---|---|---|---|
| POST | /v1/sessions | operator root, loopback only | Issue scoped token (caption/translate, 60–3600 s) |
| POST | /v1/sessions/revoke | operator root, loopback only | Revoke temporary token |
| GET | /v1/capabilities | root or valid session | Protocol, input limits and supported target catalog |
| POST | /v1/caption?target=es | caption session | PCM16 mono LE at 16 kHz, 0.2–6 s; ASR and optional translation |
| POST | /v1/translate | translate session | JSON text/source/target, at most 2000 characters |
| WSS | /v1/rooms/{room_id} | derived room invite | Opaque encrypted PCM frames |
| WSS | /v1/rtc/{room_id} | derived room invite | WebRTC SDP/ICE signaling |
| POST | /v1/synthesize | independent Voice Twin credential | approved disclosed synthetic speech; separate private host/service |

Credentials are never bundled or stored in Android preferences. Session tokens for captions/text are randomly generated, stored as hashes in process memory, scoped and revocable; root cannot be used for inference. No public AI service, no automatic cloud fallback. Translation availability depends on installed packages. 401 invalid token, 403 wrong scope, 429 capacity/rate, 400 invalid format, 503 inference unavailable. No auto-retry of sensitive audio; drop a chunk rather than building an unbounded queue.

Threat model: private host and operator are trusted; TLS protects data in transit, not from inference host. A stolen session token works until expiry or revocation; root compromise requires rotation. Native inference can outlive client cancellation. No multi-instance shared session store, no independent security audit, no claim of risk-free operation. Use explicit consent, minimal data, trusted network, short token lifetimes, model checksums, and egress isolation. See deploy/README.md.

Android optional private text client: separate screen, HTTPS only, normal platform certificate validation, no redirects, 25-second timeout, 32 KiB response bound, per-request consent and temporary token. Clears inputs/results and cancels outstanding request when leaving the screen. No implicit network fallback, no transmission of conversation or audio from Android. Deployment and build tests remain required.
