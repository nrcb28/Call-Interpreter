# Call Interpreter

Android 10 y posteriores · Kotlin / Compose · Full 0.6.12-alpha

Implementación incremental de la especificación v6.0 (29/11/2026). **No es una versión final ni un marcador telefónico.** Google Teléfono conserva la llamada; Android no concede su audio remoto a esta app.

## Funciones implementadas en código
- Interfaz Compose, sesión manual, texto compartido voluntariamente, original y traducciones.
- Traducción ML Kit en el dispositivo, catálogo de 30 idiomas, paquetes bajo demanda; hasta tres destinos desde el original.
- Detección textual de idioma (sugerencia manual), traducción bidireccional por turnos, tres frases bilingües por intención y tono, copia y edición.
- Glosario temporal por par, extractos revisables, diagnóstico P50/P95 sin contenido y reducción de destinos bajo presión térmica, RAM o ahorro de batería.
- Panel flotante manual opcional, con permiso de Android y cierre al bloquear pantalla; continuidad de mejor esfuerzo.
- Laboratorio VoIP app a app con servicio visible y notificación de colgar: relay WSS propio, invitación aleatoria, PCM cifrado AES-GCM, reproducción RX, ASR remoto de 15 idiomas candidatos y traducción cuando los modelos están instalados. Requiere desplegar el relay; no PSTN/SIP/Core-Telecom.
- Laboratorio presencial continuo Vosk (15 idiomas candidatos), importación local verificada de ZIP, traducción de finales y servicio visible con notificación de detención. Experimental: requiere modelos y pruebas físicas.
- Dictado breve exclusivamente con el reconocedor local de Android 12+ cuando esté disponible, en modo presencial.
- TTS genérico offline si hay voz instalada, únicamente previsualización presencial fuera de llamadas.
- Laboratorio Voice Twin para PC: alta explícita de voz propia, perfil cifrado y previsualización OpenVoice V2/MeloTTS en seis idiomas candidatos. Requiere modelos externos; sin integración Android/VoIP ni verificación física.
- Reglas de capacidad, revisiones, alertas numéricas y de negación heurísticas, política de recursos y autorizaciones de Voice Twin con pruebas JVM.

## Descarga y compatibilidad

[Android Full APK](https://github.com/nrcb28/Call-Interpreter/actions/workflows/full-apk.yml) publica una sola APK Full por ejecución. Incluye ML Kit, Vosk, Whisper, PocketTTS, Gemini Nano, Core-Telecom y WebRTC. Su disponibilidad en el teléfono también depende de los modelos, permisos y capacidades del dispositivo.

El mismo archivo admite Android 10 (API 29) y posteriores en ARM y x86 de 32 y 64 bits. La prueba de emulador verifica instalación, arranque y carga de bibliotecas. Para Google Teléfono, la función de subtítulos requiere que Android exponga una vista compatible durante la llamada y aún necesita validación en el Nothing Phone (1).

## Compilación

Usa JDK 17, Gradle 8.11.1, Android SDK 35, NDK 28.2.13676358 y CMake 3.22.1. Prepara el SDK con `bash tools/prepare_android_sdk.sh --native` y descarga el AAR con la huella documentada en [PocketTTS](docs/POCKET.md). El comando normal construye Full:

```sh
gradle :core:test :app:lintDebug :app:assembleDebug
```

## Uso
1. Elige idioma del interlocutor, idioma personal y destinos opcionales.
2. En Centro de idiomas, prepara los paquetes explícitamente antes de iniciar la sesión.
3. Autoriza la sesión manual, introduce texto y selecciona quién habla.
4. Revisa traducción, cifras y sugerencias. Detener y borrar elimina el estado de sesión visible.
5. El overlay requiere autorización independiente; si Android lo bloquea, utiliza la aplicación.

## Privacidad
Sin backend de contenido, historial RAM por defecto y copia cifrada opcional, sin grabaciones persistentes, sin lectura de audio celular, sin envío automático. Las descargas de modelos requieren red y decisión explícita. Los participantes deben ser informados y autorizar el tratamiento aplicable. La copia al portapapeles es voluntaria y se marca sensible; no equivale a borrar el portapapeles al terminar.

## Historial

### Novedades 0.3.0-alpha
- Voz genérica local y Voice Twin vía servidor privado HTTPS (ES/EN) con autorización exacta, anuncio de síntesis e interrupción en el transporte PCM propio.
- ASR bidireccional TX/RX y estabilización textual del idioma; laboratorio Whisper multilingüe de archivos con detección acústica.
- Historial manual cifrado con Keystore y credencial del dispositivo.
- Recursos de 44 controles principales en seis idiomas; mensajes avanzados pendientes de internacionalizar.
- Core-Telecom y WebRTC nativo opcionales; laboratorio SIP web para centralita privada. Son experimentales e independientes: WebRTC/SIP todavía no interpretan audio.
- Opciones Gradle independientes: `-PenableNano=true`, `-PenableWhisper=true`, `-PenableTelecom=true`, `-PenableWebRtc=true`. No se incluyen modelos ni SDK experimentales en la edición básica. Consulta docs/STATUS.md para límites reales y docs/QA.md para validación.

### Voice Twin local experimental
La variante opcional PocketTTS permite inscribir una referencia de voz propia cifrada, previsualizarla y seleccionarla al aprobar un mensaje inglés en una llamada propia. Consulta [requisitos del motor y modelos](docs/POCKET.md). No se incluye un modelo en el APK base; requiere validación Android y física.

### 0.4.0-alpha — estabilidad y compatibilidad
- Edición Lite (`gradle -PenableVosk=false :app:assembleDebug`): excluye Vosk/JNA y sus modelos de reconocimiento continuo; conserva texto, dictado Android cuando esté disponible y llamada PCM propia con voz humana/síntesis según proveedor. No garantiza ausencia de otras bibliotecas nativas (ML Kit).
- Centro de compatibilidad: API, ABI, página de memoria, recursos, permisos, motores incluidos y disponibilidad de archivos/modelos. No inicia grabaciones ni descargas.
- Audio cancelable, acciones de notificación vinculadas a sesión, reinicio ASR tras pérdidas y diagnóstico dBFS. Redacción manual de mensajes bilingües en VoIP.
- Síntesis genérica: 9 idiomas candidatos con anuncio; OpenVoice privado: 6 candidatos, modelos y licencias sujetos a validación; PocketTTS local: inglés.
- CI: comprobación base/Lite, inspección ELF y ZIP 16 KiB, smoke tests instrumentados API 29/35 bajo ejecución manual. No es una certificación de compatibilidad; consulta [estado](docs/STATUS.md).

### 0.5.0-alpha
- Resource-aware Vosk/Whisper selection for authorized face-to-face sessions; Whisper uses bounded utterance chunks and per-chunk acoustic language identification (optional native build).
- Session-bound large and PiP subtitles; explicit local preferences without conversation or consent storage.
- Private SIP track captions using AudioWorklet and self-hosted offline ASR/translation. Scoped session credentials, expiry, revocation, per-token rate and global inference limits. No public cloud fallback. See [API documentation](docs/API.md) and [deployment example](deploy/README.md).
- Native WebRTC media interpretation and fully validated builds remain pending. No APK or infrastructure deployment is claimed.

Android also includes an optional private text API screen. Issue a token with `python caption_server/admin.py issue --scope translate --ttl 900`; never paste the administrative token. No server is configured by default.

### 0.6.0-alpha — offline
Strict build `gradle -PstrictOffline=true :app:assembleDebug` removes Internet permission and network calling/API components. Includes a 33-phrase six-language repertoire, temporary verified TSV packs, local contextual replies, optional direct Whisper speech-to-English and TXT/simple SRT translation. Models must be imported/prepared; no universal free-text translation on a clean install without models. See [offline edition](docs/OFFLINE.md). No build/device certification yet.

0.6 call interpretation: provisional bidirectional Vosk captions, selectable receiver ASR with optional Whisper fallback, private-LAN relay, separate final/suggestion queues, approved spoken translated phrases, PiP captions. No access to cellular call audio or verified end-to-end latency yet.

### 0.6.1 — build recovery
APK profiles compile independently in `.github/workflows/full-apk.yml`; experimental runtime failure cannot cancel Lite/Standard. Each downloadable artifact requires tests, lint, signature verification, permission audit, native ELF and ZIP 16 KiB validation. Diagnostic reports are uploaded even on failure. Whisper uses NDK r28 with static C++ runtime. Full remains experimental and no build success is asserted until CI completes. See docs/BUILD_RECOVERY.md.

0.6.2 APK recovery: the Android APK profiles workflow builds Standard, Lite, Whisper, Full and a model-free recovery variant independently. Signed and structurally checked candidates are available separately from test/lint-passed alphas when CI succeeds. Recovery has only exact phrases, not full translation. See docs/BUILD_RECOVERY.md.

### 0.6.3 — interface refresh
A four-tab dashboard (Home, Translate, Tools, Settings), a shared light/dark Material 3 palette, new app icon and feature tiles, dedicated bilingual call status and caption cards, explicit hang-up coloring, and separated settings. Local/consent/security behavior retained; no additional permissions. Pending CI and device UI review.

0.6.4: permission-aware manual overlay onboarding for Android 15+, app-info and overlay settings links, refresh on return, and manual translator fallback without special permission. No automatic grant, bypass or new permissions. Overlay supports exact bundled phrase matches without ML Kit packs.

### 0.6.5 — guided setup
First-launch (including updates without the onboarding completion marker) four-step wizard: language pair, optional Android microphone/notification/overlay permission actions, explicit local model preparation, and reply/caption preferences. Can skip without changing preferences or reopen from Settings. System permission state is refreshed on return. No automatic capture, new sensitive permissions, persistent session consent or security bypass. Android may still deny restricted settings. Offline variant explicitly declares the microphone foreground service in its variant manifest for lint; validate separately. Instrumentation smoke test added; physical acceptance pending.

Manual phone companion can open a selected completed translation in Android Picture-in-Picture, using a single-use in-memory handoff expiring in 10 seconds. Does not require SYSTEM_ALERT_WINDOW, does not capture another app, and does not provide editing or live cellular subtitles in PiP. PiP support/permission is system-controlled; use split screen if unavailable. Screen lock/close clears the preview.

### 0.6.6 — call guide and readiness
Dedicated Calls tab, clear distinction between ordinary SIM calls and own VoIP, system settings/help links, explicit local English-to-Spanish text-engine test, model setup shortcuts, and VoIP readiness checks. If RX ASR/MT is unavailable or unverified, connection requires explicit acknowledgement that subtitles may be absent. System-native call captions/translation vary by device; no access to ordinary phone audio, no automatic capture, new sensitive permissions or privileged workarounds. The test only checks local text translation, not voice/calls. Hardware validation pending.

Native phone guide uses a user-triggered ACTION_DIAL shortcut (Google Phone if installed, otherwise default dialer), separates Pixel 10 and Pixel 11+ settings paths, and explains the optional second-device acoustic interpretation approach with consent. It cannot enable or implement privileged cellular call translation on unsupported devices.

### 0.6.8 — experimental native captions
Optional accessibility adapter restricted to event sources in com.google.android.as, fixed caption-like candidate resource IDs and visible non-editable, non-sensitive TextViews. These IDs are hypotheses, NOT verified Nothing OS identifiers. During an active SIM call, opt in to a 90-second metadata-only probe, then separately approve one candidate for a 10-minute local translation session. No root traversal, screenshot, gesture, notification reading, protected-data bypass or automatic input. Stops on call end, lock, expiry, disconnect or leaving visible/PiP mode. Android may refuse the service or expose no matching views; this is not universal call translation. Manual ACTION_PROCESS_TEXT is available where text selection is supported. Suggested English replies are local templates; manually paste into the system's typed reply UI if supported. No server, auto-send or call audio access. Real device verification pending.

### 0.6.9 — native caption validation hardening
Extracted a clock-injected session lifecycle with JVM tests for strict phase progression, ID filtering, expiration, call end, lock, disconnection, duplicate text, and stale epochs. Native caption UI checks installed models before arming, clears on screen-off, labels previous translations and hides stale reply suggestions. Emulator smoke checks now run on PRs (Lite shared UI on API 29 and 35). These cannot verify actual proprietary Live Caption text export on Nothing OS. No new permission or expanded reader scope.

#### 0.6.10 — local captions and editable call replies

The experimental native caption adapter displays only the current translation, clears stale captions, and offers editable local replies with manual copy. Prepare the selected language pair from the call screen. Full includes the optional local engines and app-to-app call tools. Ordinary Google Phone call translation on Nothing Phone (1) still requires physical verification. See [build evidence and the Nothing test procedure](docs/QA_NATIVE_CAPTION.md).

#### 0.6.11 — continuous captions and recovery fixes

The native-caption screen keeps fresh completed translations paired with their original text while newer revisions arrive. It clears expired captions, reports when the probe receives no text, and scopes consent to the confirmed view and window. The manual translator preserves in-progress text on rotation, the floating preview marks long translations as excerpts, and model preparation can be cancelled. SIM call support on Nothing Phone (1) requires physical validation. See [device checks and test scope](docs/QA_NATIVE_CAPTION.md#0611-alpha).
