# Call Interpreter Full 0.6.10-alpha

## Alcance y estado

La traducción automática de llamadas normales en Google Teléfono sigue **sin verificar en el Nothing Phone (1)**. El adaptador depende de que Live Caption exponga el texto de la vista elegida mediante un evento de accesibilidad autorizado. Los identificadores permitidos son hipótesis. Una llamada SIM real debe superar T03–T06 para aprobar la integración.

La base de trabajo fue `8f31febc2d57a80562001e45399f9634fef23735`. Se ejecutaron `git fetch --all --prune`, `git status --short`, `git log -8 --oneline` y `git ls-remote --heads origin`. La rama remota coincidía con la revisión del traspaso. Se actualizó la rama de la [PR #7](https://github.com/nrcb28/Call-Interpreter/pull/7) en avance rápido. `main` estaba en `d6847421a6cc2d392914a038d23c7948114fa1b4`.

## Cambios auditados

| Archivos | Comportamiento |
|---|---|
| `core/…/NativeCaptionLifecycle.kt`, `NativeCaptionPolicy.kt` | Búsqueda de metadatos de 90 s y consentimiento separado para una única vista durante un máximo de 10 min. El estado indica si la búsqueda agotó el plazo sin una vista compatible. Se invalida la publicación por época y revisión. El original, traducción y plantillas dejan de mostrarse tras 15 s sin una revisión nueva. El valor es una política de caducidad, no una medición de latencia. |
| `NativeCaptionActivity.kt`, `NativeCaptionService.kt`, `NativeCaptionSession.kt` | Trabajadores independientes para traducción y plantillas con revisiones confladas. Se comprueban plazo, revisión, llamada, pantalla interactiva y bloqueo antes de publicar o copiar. La pantalla muestra original y traducción local, revisiones, tiempo restante y parada. Se añaden redacción reversible, edición final y copia voluntaria marcada como sensible. La aplicación confía al sistema la gestión del portapapeles. En Android antiguos, reemplaza el contenido manualmente al acabar si lo copiaste. |
| `MainActivity.kt`, `SetupActivity.kt`, `CallHelpActivity.kt` | El texto seleccionado o compartido requiere revisión antes de abrirlo en el traductor. Solo se acepta texto plano de hasta 4.000 caracteres sin controles indebidos. La preparación abre los idiomas seleccionados y actualiza los modelos y preferencias al regresar. La guía Nothing explica qué activar y cuándo usar el traductor manual o la pantalla dividida. |
| `backend/{relay,rtc_signaling}.py` y pruebas | Se reproducían la reutilización inmediata de una invitación y el bloqueo de la prueba de señalización. La limpieza retira invitaciones y notifica al otro extremo incluso si el contexto ASGI se cancela. Las pruebas esperan a que el servidor haya procesado el cierre. Estos servicios siguen siendo opcionales e independientes de Live Caption. |
| `app/build.gradle.kts`, workflows Android | Versión 0.6.10-alpha, código 16. La matriz de APK conserva las cinco ediciones y sus comprobaciones de firma, permisos y 16 KiB. El lanzamiento manual de Android CI amplía la matriz de instrumentación y añade Full en API 35. |

### Funciones y preparación

| Función | Dónde abrirla y qué necesita |
|---|---|
| Live Caption | Llamadas → Subtítulos nativos. Paquetes de texto preparados y opt-in en ambas fases. Solo se examina la fuente del evento del paquete permitido. Se descartan password, campos editables e invisibles y la señal de datos sensibles de API 34+. El sondeo inicial no llama a `node.text`. |
| Texto y respuestas | Traducir para escribir o pegar manualmente, o usar la selección/compartición del sistema si está disponible. Las sugerencias de Live Caption son plantillas contextuales. La opción de redactar traduce de tu idioma al del interlocutor para revisión y copia manual. La voz para las respuestas de Google Teléfono se elige en el sistema. |
| Conversación presencial | Herramientas → Interpretación presencial o Whisper. Prepara los modelos correspondientes y concede micrófono para la sesión que inicies. [Guía de modelos](OFFLINE.md) |
| Documentos e historial | Herramientas → Documentos para TXT/SRT locales. El historial cifrado se guarda únicamente al solicitarlo desde la función correspondiente. |
| Gemini Nano y PocketTTS | Gemini Nano depende del soporte local del dispositivo. PocketTTS requiere su modelo compatible e inscripción voluntaria. La ruta de subtítulos y redacción continúa con ML Kit y plantillas si estos motores están ausentes. [PocketTTS](POCKET.md) |
| Llamadas propias | VoIP/Telecom y WebRTC siguen disponibles en Full como laboratorios de llamadas app a app con infraestructura propia opcional. [VoIP](VOIP_LAB.md) |
| Offline estricto | Perfil independiente sin permiso INTERNET ni descargas. La traducción neuronal requiere que los paquetes ya estén disponibles. El repertorio local cubre frases exactas cuando falta el motor o el modelo. [Edición estricta](OFFLINE.md) |

### Límites de plataforma

`AudioManager.MODE_IN_CALL` verifica el modo telefónico publicado por Android sin permisos de llamada. Por sí solo no acredita tipo de llamada, interlocutor o ruta Bluetooth. Si el sistema devuelve otro modo, si se suspende la actividad fuera de PiP o si se bloquea el dispositivo, el adaptador deja de aceptar texto. Se conserva `FLAG_SECURE`. En un dispositivo que oculte PiP o no exponga el nodo, el diagnóstico y la traducción manual siguen disponibles. La app no pide un rol de marcador ni captura audio de Google Teléfono.

[Política Android de entrada de audio](https://developer.android.com/media/platform/sharing-audio-input) · [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) · [Subtítulos de Google](https://support.google.com/accessibility/answer/9350862?hl=es) · [Ajustes restringidos](https://support.google.com/android/answer/12623953?hl=es)

## Prueba reproducible en Nothing Phone (1)

1. Anota solo las versiones de Android, Nothing OS, Google Teléfono y Android System Intelligence en Ajustes. En Ajustes → Accesibilidad → Subtítulos automáticos, activa el interruptor principal, comprueba el paquete inglés, selecciona **Siempre** en **Subtitular llamadas**, activa **Escribir respuestas durante llamadas** y elige la voz del sistema. La configuración observada en el traspaso mostraba estos controles con el interruptor principal apagado.
2. En Call Interpreter prepara inglés y español desde Configuración inicial y prueba la traducción fija en Ayuda y pruebas. Usa Wi‑Fi para descargar los paquetes antes de llamar. Confirma la disponibilidad de Live Caption primero en una llamada de prueba con un participante informado. Comprueba la respuesta escrita del sistema.
3. Abre Llamadas → Subtítulos nativos durante la llamada. Usa pantalla dividida si ambos paneles se pueden mantener visibles. Si Android permite autorizar el servicio, concédelo desde Accesibilidad. Pulsa **Buscar vista de subtítulos** tras confirmar el consentimiento. Registra solo si aparece un candidato y cuántas revisiones acepta la fase de lectura. Si el plazo termina sin candidato elegible, conserva ese resultado y usa el traductor manual. Si hay candidato, elige uno y confirma por separado. PiP se ofrece durante la fase autorizada, según la política del dispositivo.
4. Lee al menos diez frases de prueba, por ejemplo *The meeting is on Friday*, *The train leaves at nine*, *Please repeat the last sentence*, *I need two tickets*, *How much does it cost?*, *I am waiting outside*, *The package arrived today*, *I cannot hear you clearly*, *We can speak tomorrow*, *Please send the address again*. Añade un silencio de 15 s y un solapamiento breve. Mide el tiempo de aparición del original nativo a la traducción correspondiente y, si es observable, el tiempo total desde el final de la frase. Registra solo número de ensayo, tiempos y fallos. Calcula p50 como mediana y p95 por rango más próximo. Cuenta por separado frases ausentes, revisiones descartadas y errores de significado.
5. Revisa una plantilla y redacta una respuesta ES→EN. Cambia su traducción antes de copiarla y comprueba que se puede pegar voluntariamente en la interfaz del sistema. Si el sistema no permite pegar, marca ese subcaso con el resultado observado. Repite con datos móviles y Wi‑Fi desactivados y SIM registrada, tras comprobar que los paquetes existen.
6. En pruebas separadas detén manualmente, sal de PiP, cambia la orientación, cuelga, apaga la pantalla, revoca el servicio y deja expirar cada fase. Verifica que el texto y los resultados tardíos desaparecen y se exige nueva autorización. Prueba llamadas entrantes con pantalla bloqueada, Bluetooth, espera y Wi‑Fi Calling según disponibilidad. Observa consumo, calor, estabilidad y legibilidad con fuentes grandes y modo oscuro durante una sesión prolongada. Evita grabar o conservar conversaciones.

## Evidencia de ejecución

Fecha de ejecución **2026-11-29 UTC**. Código `abe8d60874edcbe8ed30a7967265b348a4b673cd`. Para la compilación de la PR, GitHub registró el SHA de checkout `d96daf450eca7eb7a4c77fb499206fd4028d0e76`, merge sintético con `main` como ancestro del código. El lanzamiento manual de Android CI usó el SHA de la rama. Entorno de CI Ubuntu 24.04, Temurin 17, Gradle 8.11.1, Kotlin 2.2.21, AGP 8.10.1, Android SDK y build-tools 35.0.0, NDK 28.2.13676358 y CMake 3.22.1 para builds nativos. Repetición local de Python en Linux, Python 3.12.14 y build-tools 35.0.0 para la inspección de APK.

| Comprobación | Resultado |
|---|---|
| Cinco perfiles APK | **PASS** Recovery, Lite, Standard, Whisper y Full. `:app:assembleDebug`, firma y permisos, inspector ELF y ZIP de 16 KiB, `:core:test` y `:app:lintDebug`. En el informe Full, 52 pruebas JVM, 0 fallos y 0 ignoradas. `:app:testDebugUnitTest` se ejecutó con resultado **SKIP / NO-SOURCE**. [Run de perfiles](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308214051) |
| Verificación base, Lite y estricto | **PASS** Tareas `:core:test`, `:app:lintDebug` y `:app:assembleDebug` según el perfil. El APK estricto del artefacto 15329066697 se descargó y se volvió a verificar con `aapt dump permissions`. Carece de `INTERNET`. [Android CI](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308210007) |
| Motores opcionales | **PASS** Compilación individual de Nano, PocketTTS, Whisper, Telecom y WebRTC, más la compilación combinada en Full. **NOT RUN** Inferencia con modelos en el Nothing, audio real entre dispositivos y calidad de síntesis. [Android CI](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308210007) |
| Backend, voz y herramientas | **PASS** Job `backend-tests` que había quedado cancelado en el traspaso. `python -m pytest -q` en backend (7), voice_twin (6), tools (3) y caption_server (3). Backend repetido 20 veces durante el diagnóstico. `python -m py_compile` de los puntos de entrada modificados y de voz. |
| SIP | **PASS** `npm install --ignore-scripts`, `npm run check` y `npm run build`. `npm audit --json` registró 0 avisos. **NOT RUN** Pruebas con centralita o dispositivos físicos. |
| Resolución Gradle local | **FAIL** El primer intento local de `:core:test` no resolvió el plugin AGP 8.10.1. Se ejecutaron las tareas equivalentes en CI con éxito. |

### Seguridad de dependencias

- Full resolvía Guava `31.0.1-jre`. Tras fijar `33.8.0-android` se confirmó su resolución en `debugRuntimeClasspath` y se repitieron compilaciones y pruebas. La consulta OSV de las 131 coordenadas Maven extraídas del informe final devolvió cero coincidencias. Las consultas por commit de Whisper y Sherpa tampoco devolvieron coincidencias. El análisis no caracteriza todos los componentes internos de AAR binarios. [Informe de diagnósticos Full](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308214051/artifacts/15329017431) · [Aviso de Guava](https://osv.dev/vulnerability/GHSA-xxph-c9ww-hj94)
- `pip-audit --strict -r backend/requirements-test.txt -r voice_twin/requirements-test.txt` pasó después de actualizar Starlette a 1.3.1, cryptography a 50.0.0 y pytest a 9.0.3. Se conservaron las rutas de comunicación opcionales.
- **FAIL** La auditoría separada de `caption_server/requirements.txt` detectó avisos en SentencePiece 0.2.0 y Stanza 1.1.1. Argos Translate 1.9.6 fija ambas versiones y Argos 1.11.0 aún fija una versión de Stanza afectada. No se forzó una combinación sin soporte ni se desplegó el servicio. Es un riesgo pendiente del servidor opcional, ajeno a la ruta local de la APK. [SentencePiece](https://osv.dev/vulnerability/PYSEC-2026-1909) · [Stanza](https://osv.dev/vulnerability/PYSEC-2026-3075)

## APK Full entregada

| Dato | Resultado |
|---|---|
| Paquete | `com.callinterpreter`, versión `0.6.10-alpha`, versionCode `16`, minSdk 29, targetSdk 35 |
| Motores de compilación | `-PenableVosk=true -PenableWhisper=true -PenablePocket=true -PenableNano=true -PenableTelecom=true -PenableWebRtc=true` |
| Artefacto | `15328982940`, 77.863.502 bytes ZIP. [Descarga de GitHub Actions](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308214051/artifacts/15328982940) |
| APK | `Call-Interpreter-0.6.10-full-experimental-alpha.apk`, 197.722.061 bytes |
| SHA-256 APK | `0bc2c97323e057bf1f2499ef1b1afb4093ff540288a3a7cf362cd323e21fa437` |
| SHA-256 ZIP | `32ced09703608eb9989e743d232fce16b6bf1a7ccd3381a72e3610c1e2cae0a3` |
| Firma | APK Signature Scheme v2 verificado. Un certificado Android Debug RSA 2048. Huella SHA-256 `d705b4656a799b9ce96b288a7add43383c4adcedc62890b165f0499180271307`. |
| Nativo | `arm64-v8a` y `x86_64`. 22 bibliotecas pasan la inspección ELF. ZIP alineado a 16 KiB. |

Verificación independiente de los bytes descargados con `unzip -t`, `sha256sum -c SHA256SUMS.txt`, `apksigner verify --verbose --print-certs`, `aapt dump badging`, `aapt dump permissions`, `aapt dump xmltree`, `python tools/check_apk_native.py --strict` y `zipalign -c -P 16 -v 4`. Se comprobó que el APK Full carece de `READ_CALL_LOG`, `READ_PHONE_STATE`, `CALL_PHONE` y `CAPTURE_AUDIO_OUTPUT`. El servicio conserva `BIND_ACCESSIBILITY_SERVICE`, los dos tipos de evento previstos y el paquete `com.google.android.as`. Full conserva `INTERNET` para funciones de red opcionales.

El certificado de este build difiere del 0.6.9 Full del traspaso (huella SHA-256 `cae162b954bd473f2a754bca37e863b8c62be030948b9cb12e53b84b732cdfef`). Android rechazará una actualización directa de esa APK firmada con otra clave. No se tuvo acceso a la clave del propietario. Antes de quitar una instalación existente, conserva los datos que necesites. Una desinstalación puede eliminar el historial local, preferencias y modelos.

## Matriz de aceptación

| ID | Estado | Evidencia y límites |
|---|---|---|
| T01 | **PASS** compilación, paquete, ABI, firma y arranque Full en API 35. **NOT RUN** instalación arm64 en Nothing | La instrumentación usa una compilación separada del mismo código. La firma difiere de la compilación 0.6.9 recuperada, por lo que esa actualización directa es incompatible. |
| T02 | **PASS parcial** | Arranque, recreación e inicio de asistente sin activar captura. **NOT RUN** restricción del permiso y revisión de instrucciones en el fabricante real. |
| T03 | **NOT RUN** | No hubo un Nothing Phone (1) accesible por ADB ni una llamada SIM consentida. Live Caption inglés y respuesta escrita del sistema siguen sin comprobación física. |
| T04 | **PASS** política JVM. **NOT RUN** integración | Se verificaron separación en dos fases, lista fija, ámbito y plazo. No se ha observado un ID de Live Caption válido en el Nothing. |
| T05 | **NOT RUN** | Original y traducción EN→ES de frases de una llamada SIM, con modelos instalados. |
| T06 | **NOT RUN** | Edición, copia y pegado de una respuesta en la interfaz nativa del Nothing. |
| T07 | **PASS** manifiesto del perfil estricto. **NOT RUN** llamada física | La ruta Full sin Wi‑Fi ni datos, las conexiones atribuibles y la operación SIM siguen pendientes. |
| T08 | **PASS** verificaciones automatizadas de ámbito | Se comprobaron permisos del APK, filtros de paquete/ID, visibilidad, edición, contraseña y sensibilidad. **NOT RUN** comportamiento de eventos protegidos en Android System Intelligence real. |
| T09 | **PASS** transiciones unitarias | El cierre, bloqueo, desconexión, cambio de revisión y caducidad invalidan resultados. **NOT RUN** colgar, espera, revocar, apagar pantalla y perder proceso durante llamada SIM física. |
| T10 | **PASS parcial** | Recreación de actividad y estado inicialmente inactivo en el emulador. **NOT RUN** interacción PiP o pantalla dividida durante una llamada, rotación física, teclado, fuentes grandes y tema oscuro. |
| T11 | **NOT RUN** | Modelos EN/ES ausentes o retirados y presión real de memoria en Nothing. |
| T12 | **NOT RUN** | No se midieron p50/p95, calidad EN→ES, arranque en frío, consumo o temperatura en hardware. |
| T13 | **PASS** | Cinco perfiles APK y los 18 jobs del lanzamiento manual de Android CI. Instrumentación Lite x86_64 en API 29, 30, 31, 33, 34, 35 y 36, y Full x86_64 en API 35. [Perfiles APK](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308214051) · [Android CI](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308210007) · [Informe de instrumentación Full](https://github.com/nrcb28/Call-Interpreter/actions/runs/46308210007/artifacts/15329335305) |

La validación del Nothing es el criterio de aceptación pendiente. Si el sistema no expone el texto de la vista permitida, el resultado físico debe registrarse como incompatibilidad con la traducción automática en esa configuración. La traducción manual y las respuestas nativas del sistema quedan disponibles según el dispositivo.

## 0.6.11-alpha

- Durante una sucesión rápida de cambios, se muestra una traducción disponible con su original y se indica si hay una revisión posterior pendiente. El resultado caduca 15 s después de recibir su original y se invalida al cerrar sesión o al desaparecer el subtítulo. Las plantillas se reutilizan mientras corresponden al mismo grupo de frases.
- La autorización se vincula a la ventana y al identificador elegidos. Abandonar el modo de llamada invalida la sesión, con escucha de cambios en API 31+ y comprobaciones periódicas. Android puede mantener el mismo modo y la misma ventana al cambiar de conversación. En llamada en espera o al saltar a otra llamada, detén la sesión y vuelve a autorizarla.
- La búsqueda distingue entre no detectar una vista y no recibir texto de una vista confirmada. Durante el sondeo, el código no consulta el texto que Android pueda incluir en sus eventos.
- El texto compartido conserva la confirmación en memoria durante un giro de pantalla. Volver a seleccionar el mismo modo conserva el borrador. El selector de documentos conserva el formato y la copia de exportación confirmada queda en memoria durante el cambio de configuración. PiP marca traducciones largas como vistas parciales. El asistente permite cancelar la espera del paquete y vuelve a mostrar el estado de los modelos.
- Añade a la prueba física un tramo de habla continua, un subtítulo que se borre y reaparezca y una prueba de cambio de llamada con participantes informados. Comprueba el aviso de rotación, el pegado manual de respuestas y la visibilidad de PiP según las opciones del fabricante. Las pruebas sintéticas y de emulador no aportan evidencia sobre qué texto autoriza Nothing OS durante llamadas SIM.

## 0.6.13-alpha · diagnóstico de una llamada normal

La búsqueda de la vista de subtítulos se puede iniciar sin paquetes de traducción. La fase que lee la vista autorizada solo se ofrece con los dos idiomas preparados. Durante la búsqueda se muestran contadores del paquete previsto. Es posible copiar el diagnóstico sin incluir conversaciones, números de teléfono, identificadores de vista o capturas.

1. En Nothing Phone (1), busca **Subtítulos automáticos** en Ajustes → Accesibilidad o en el control de volumen. Comprueba el idioma inglés y **Subtitular llamadas** si aparece. Si la función está activa pero el recuadro no se muestra, comprueba el ahorro de batería y vuelve a probar durante una llamada SIM con un participante informado.
2. Con la llamada activa y el recuadro visible, abre Call Interpreter → Llamadas → Subtítulos nativos y autoriza la búsqueda. Pide una frase de prueba en inglés. La búsqueda consulta metadatos de los eventos admitidos; el código no consulta el texto de la vista hasta la segunda autorización.
3. **Sin eventos** significa que el adaptador no vio eventos del tipo esperado procedentes del paquete previsto en ese intento. **Sin fuente accesible**, **sin identificador** o **fuera del filtro** sitúa el problema en la vista que Android entregó o en su elegibilidad. Ver subtítulos en pantalla no implica que el sistema entregue esa vista a otra aplicación. Si aparece una vista elegible, prepara los idiomas si hace falta, repite el sondeo y confirma por separado el acceso a esa vista.
4. Pulsa **Copiar diagnóstico** para compartir manualmente el estado del servicio, el modo de llamada y los contadores. El informe permanece en memoria tras la espera del sondeo mientras la pantalla sigue abierta. Si la llamada no ofrece una vista autorizada, el traductor manual se abre con los idiomas seleccionados cuando está inactivo. Puedes escribir o pegar el texto que el sistema permita seleccionar y copiar una respuesta traducida.

Nothing documenta Live Caption para Phone (1). Las llamadas subtituladas y las funciones nativas de traducción y respuesta dependen del dispositivo. Las API públicas de Android no dan a una APK ordinaria la pista de audio remota de Google Teléfono. La traducción de voz del sistema documentada por Google para Pixel es una función del dispositivo. [Nothing Phone (1)](https://nothing.community/en/d/1434-upgrade-to-nothing-os-15-powered-by-android-13) · [Subtítulos automáticos](https://support.google.com/accessibility/android/answer/9350862?hl=es) · [Captura de audio en Android](https://developer.android.com/media/platform/sharing-audio-input) · [Traducción de llamadas en Pixel](https://support.google.com/pixelphone/answer/16477051?hl=es)
