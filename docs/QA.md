# Acceptance plan (not executed on physical devices)

## Build
- JDK 17, Gradle 8.9, Android SDK 35. Run core tests, Android lint, debug assembly.
- Review merged manifest: no privileged call/audio permission; no accessibility or call log access.
- Inspect third-party SDK network traffic, licenses and dependency inventory before release.

## Manual test matrix
1. Android API 29/30/31/33/34/35 and current stable releases; Pixel/Samsung/other OEM.
2. Select all 30 languages, prepare only needed models, airplane mode translation with models installed; missing models must fail visibly.
3. Translate from the original to up to three destinations; check source preserved. Check numbers and negations manually; risk rules are heuristic.
4. Cancel during inference, change language, rotate, pause/end. No stale suggestions, no persisted transcript.
5. Consent denied and revoked, overlay permission denied/revoked, lock screen and app switching. Panel must not obscure call controls; stop if blocked by OS.
6. On-device dictation on API 31+: deny microphone; unavailable model; result must not send automatically; stop or leave activity.
7. TTS only in local preview: offline voice availability, language match, stop.
8. Diagnostics contain no original text, PCM, phone numbers or credentials.
9. Verify VoiceApprovalGate rejects edited text, expired/replayed token, revoked consent and emergency.
10. Before enabling VoIP, run separate two-endpoint test for TX/RX, loss, echo, Bluetooth, emergency exclusion and interruption.
11. Before enabling Voice Twin, verify consent, enrollment only of user's voice, encryption, disclosure, model license, cancellation, deletion, no authentication or unrestricted delegation.
12. Accessibility: large font, RTL, keyboard, screen reader. UI translations are still pending.

Record actual device/OS/model version and pass/fail; never report planned results as measured.

13. VoIP FGS: permiso de notificaciones, inicio visible, invitación caducada, bloqueo, silencio/colgar desde notificación, rotación y vuelta a pantalla, muerte de proceso, captura presencial simultánea rechazada. Validar que el audio se libera y no se reinicia automáticamente.

14. Cancelar inicio VoIP antes del handoff, volver desde notificación antigua, intentar retirar un modelo ML Kit mientras hay captura, cambiar idiomas con borrador abierto. Comprobar que no hay reanudación ni resultado obsoleto.
15. Verificar las alertas de negación para ES/EN/FR/DE/IT/PT con revisión humana. Son indicadores heurísticos, no certificación semántica.
