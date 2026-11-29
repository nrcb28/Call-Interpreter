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

## Gates 0.3
- WAV PCM16 inválido, longitud máxima, endian, resampling, buffer cancelado, voz sintética solo tras aprobación y anuncio; no audio nuevo tras cancelación local salvo lo ya en cola del transporte.
- Probar voz genérica y servidor privado ES/EN: token incorrecto, texto editado, cambio de turno, silencio, salida, timeout, cierre de servidor, perfil revocado. Confirmar que no se transmiten referencias vocales y que no existe fallback remoto silencioso.
- Historial: autenticación cancelada, cambio de credencial, atomicidad, borrado de clave, pérdida de proceso, noBackup y captura de pantalla bloqueada. Confirmar que no hay copia sin acción explícita.
- ASR TX/RX simultáneo: recursos, eco, separaciones y discontinuidades. Whisper: hashes, modelos multilingües, UTF-8, falta de memoria, modo avión y límites de archivo; native call cancellation not immediate.
- Core-Telecom: llamada interrumpida por SIM, mute, rutas Bluetooth, CallStyle y finalización sin retención. WebRTC: dos móviles, LAN/STUN, oferta/respuesta/ICE, permiso y salida. SIP: centralita aislada, extensiones internas, registro, rechazo, colgar y TLS; sin PSTN.
- Probar etiquetas UI en seis locales, RTL, fuentes grandes y TalkBack. No declarar traducción completa hasta traducir estados y mensajes avanzados.

- [ ] PocketTTS: instalación del AAR y modelo verificado, inscripción visible, credencial incorrecta/cancelada/caducada, eliminación de referencia, síntesis inglesa, privacidad sin red, cancelación nativa, envío TX con divulgación y retorno a voz humana. Ejecutar en dispositivos físicos con límites de memoria y térmicos.

## 0.4 acceptance gates
- Build base and Lite independently, including Lint and JVM tests. Run emulator-smoke API 29/35 manually. Test 16 KiB on a suitable emulator/device; ELF and ZIP checks alone do not prove runtime compatibility. Optional native variants still need independent alignment audits.
- Test cancellation during capture, playback, connection setup, and authentication. Old notifications must not stop or mute a new session. Test repeated start/stop, rapid language edits and overlay revocation.
- Simulate loss, duplicates, queue overflow and rapid turn changes. Check ASR resets and no perpetually pending translations. Measure end-to-end delay, memory and thermal behavior under load.
- Validate manual drafts without ASR suggestions, stale session/turn rejection, provider/locale switching and review of translated text. Confirm disclosure, stop and no hidden fallback for each installed voice. Test Chinese locale matching and the six OpenVoice candidates separately.
- Local results in 0.4: 18 assertions for StreamContinuity/AudioLevel compiled with Kotlin; 2 pytest cases for ELF parser, source blob hashes matched. No Android instrumentation/CI result claimed.

## 0.5 gates
- Whisper chunker: silencio, mínimo de voz, duración máxima, discontinuidad, cancelación, modelo ausente y presión de recursos. Comprobar latencia y calentamiento reales.
- PiP: sesión incorrecta, bloqueo, salida, cierre de sesión y soporte OEM. Preferencias: restauración, ausencia de texto/secretos y reset.
- Caption API: permiso incorrecto, TTL, revocación, root rechazado en inferencia, tamaño y formato PCM, rate-limit, ocupación del motor, no logs ni egress, administración no accesible desde proxy. Prueba con modelos reales y dos extensiones SIP; no declarar producción sin auditoría.

- Android API client: invalid cert, redirects, expired/revoked token, wrong scope, malformed/oversize response, leaving Activity, no implicit fallback, no transmission until explicit authorization.

## 0.6 offline gates
- Build strict APK and inspect final permissions and removed components. Try airplane mode with a clean install, prepared model cache and local file imports; verify no auto-download and no browser or external voice provider. Test Vosk/Whisper/Pocket optional builds individually. Check final merged manifest and logcat/network isolation.
- Phrasebook exact/ambiguous matches, negation, custom TSV SHA, malformed UTF-8, import cancellation, no automatic use of custom phrases. Review translations with native speakers.
- Whisper direct English: valid multilingual model, non-English audio, silence, incorrect model, output label and cancellation; no MT model needed. TXT/SRT limits, malformed timestamps/markup, preserving untranslated lines, cancellation, local plaintext export and no unintended persistence.

- Llamadas 0.6: simular revisiones rápidas, resultados provisionales retrasados, final, silencio, cambio de turno, pérdidas, mute y síntesis. No mostrar resultado antiguo ni transmitir borrador provisional. Separar carga de sugerencias de subtítulos definitivos. Probar AUTO/VOSK/WHISPER, falta de MT, modo ahorro, Whisper RX directo en inglés y PiP. Verificar traducción con dos dispositivos en LAN privada sin salida a Internet y con TLS válido. Medir latencia E2E independientemente del tiempo de procesamiento mostrado.

## 0.6.6 gates
- Call help reachable from Home, Calls, Settings; OEM settings intents fail gracefully, strict offline hides official web links. Verify test uses real EN/ES model, absent-model state, cancellation and no network fallback. No simulated test result.
- VoIP preflight: change languages/engine, return from import, absent ASR, missing MT, direct Whisper English, timeout, model-ready case; never auto-connect, require explicit voice-only acknowledgement if not ready, reset consent on endpoint/code changes. Validate on two devices. Ordinary Google Phone incoming call must not trigger capture or claim live translation.

CallReadinessTest covers absent engine, unknown/absent MT, pending check, ready case, consent and explicit degraded connection. Hardware and runtime readiness can still change after the check.

Native phone guide: ACTION_DIAL explicitly opens Google Phone if available, otherwise default dialer; no phone number, no automatic call, no dialer-role change. Verify native instructions and fallback on non-Pixel Android. Test second-device acoustic interpretation only with informed participants; no claim of cellular capture on the same device.

0.6.8: test native caption opt-in, restricted service denial, inactive and non-call events ignored, metadata-only candidate search, exact package/id and sensitive/editable/password rejection, separate read authorization, PiP exit, lock, call end, expiry, model absent, local text selection ACTION_PROCESS_TEXT, manual reply copy. Candidate IDs intentionally unverified; absence is unsupported, never expand to other app trees or bypass protections. No claim of live compatibility before physical Nothing test.

0.6.9: unit test the pure native caption lifecycle and run API 29/35 emulator smoke tests. Full profile still needs physical phone and model preparation tests. On Nothing Phone (1), verify actual Live Caption call text with a consenting participant, authorization, exact compatible candidate ID, EN→ES model, multiple phrases, clear on hangup/lock/PiP exit, and manual system reply. If no eligible text is exposed, report unsupported; do not broaden service access. No hardware certification from CI.

0.6.10 evidence, package verification, and the physical Nothing Phone (1) test procedure are in [QA_NATIVE_CAPTION.md](QA_NATIVE_CAPTION.md).
