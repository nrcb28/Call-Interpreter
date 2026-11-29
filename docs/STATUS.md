# Estado de implementación — 0.6.0-alpha

Estados: «código» significa implementación publicada, no aceptación funcional. «Laboratorio» significa integración experimental separada. No se ha compilado el APK completo en el entorno de trabajo ni se dispone de pruebas físicas confirmadas.

| Área | Estado y límites |
|---|---|
| Google Teléfono | Panel manual opcional; sin acceso al audio celular remoto |
| Traducción | ML Kit local, catálogo de 30 idiomas; validación física pendiente |
| Idioma dinámico | Identificación textual estabilizada, corrección manual; no detección acústica continua |
| ASR | Vosk, 15 modelos candidatos; pistas TX/RX independientes en relay propio; modelos y rendimiento pendientes |
| Whisper | Laboratorio JNI opcional, archivo WAV autorizado de hasta 20 s; no streaming |
| Voz genérica | TTS local en 9 idiomas candidatos, confirmación y divulgación audible en TX propio; requiere voces instaladas y pruebas |
| Voice Twin local | PocketTTS inglés opcional, referencia propia cifrada, credencial y aprobación en TX; sin validar AAR, modelo ni dispositivo |
| Voice Twin privado | OpenVoice/MeloTTS en PC propio, HTTPS opcional, 6 idiomas candidatos, sin subida de referencias desde Android; pendiente E2E |
| VoIP | Relay WSS PCM propio, servicio visible, ASR bidireccional y síntesis aprobada; no PSTN |
| Core-Telecom | Adaptador opcional para llamadas salientes propias; no retención ni llamadas entrantes |
| WebRTC | Laboratorio audio humano nativo y señalización; sin adaptación ASR/TTS ni TURN |
| SIP | Laboratorio web SIP.js y ejemplo Asterisk privado; sin PSTN, ASR ni TTS |
| IA local | Gemini Nano opcional; edición base con plantillas, sin respuesta autónoma |
| Historial | Instantánea textual voluntaria AES-GCM/Keystore; no guardado automático ni audio |
| Internacionalización | 44 controles en ES/EN/FR/DE/IT/PT; traducción integral pendiente |
| Calidad | En 0.4: 18 comprobaciones aisladas de StreamContinuity/AudioLevel con Kotlin y 2 pruebas pytest del inspector ELF (fuentes con hashes cotejados); CI integral y dispositivos pendientes |
| Publicación | Alpha no lista para producción; auditorías, licencias y Play pendientes |

| Compatibilidad | Edición Lite sin Vosk/JNA, centro de diagnóstico, inspección 16 KiB y smoke tests API 29/35 configurados; APK no verificado |

No introducir permisos privilegiados ni soluciones de accesibilidad para interceptar llamadas. No simular capacidades de audio. Los objetivos p95/RTF son metas, no resultados. No se incluyen pesos de modelos ni credenciales.

## Puerta de entrega
1. Compilar APK base y cada variante opcional (Gemini Nano, Whisper, Core-Telecom, WebRTC, PocketTTS), ejecutar pruebas, lint y auditar manifiesto combinado.
2. Probar entre dispositivos, rutas Bluetooth, rotación, pantalla bloqueada, desconexión, autenticación, revocación y ausencia de texto/voz en logs.
3. Medir latencia, memoria, temperatura, calidad lingüística y voz, compatibilidad de idiomas y dispositivos.
4. Completar adaptadores de medios WebRTC/SIP para interpretación y despliegues autorizados, internacionalización y accesibilidad.
5. Validar licencias, consentimiento, tratamiento local y documentación de publicación.

## Registro histórico de ampliaciones
## Ampliación 0.2: calidad y contexto
- Respuestas deterministas según intención (pregunta, horario, importes, credenciales, saludo); no es un LLM.
- Glosario temporal con coincidencia exacta y restauración validada; si el motor altera marcadores se vuelve a traducir el original y se avisa.
- Extractos de hasta 12 turnos bajo petición, sin inferir compromisos; exportación voluntaria mediante copia.
- Percentiles locales de hasta 200 mediciones, informe JSON sin conversación; adaptación básica a estado térmico, RAM y ahorro de energía.
- Pruebas JVM añadidas; todavía no se dispone de ejecución CI confirmada.

- Llamada propia: servicio de micrófono visible iniciado desde Activity autorizada, invitación efímera en RAM, acciones de silencio y colgar desde notificación; sin reinicio automático ni Core-Telecom. Pruebas de bloqueo y continuidad pendientes.

- Hardening 0.2: cancelación de inicio VoIP pendiente, acciones de servicio antiguas, bloqueo de cambios de modelos durante audio propio y alertas heurísticas de negación en seis idiomas. El motor local de borradores no se ejecuta en segundo plano.

## 0.3 — salida vocal propia
- Android TTS offline genérico ES/EN, confirmación por texto/turno, anuncio audible y sustitución temporal de PCM TX solo en VoIP propio. Interrupción en UI, silencio y salida de Activity; sintetización no disponible en Google Teléfono. Pendiente validación con dos teléfonos. No es Voice Twin personalizado.

- Historial opcional: una instantánea de texto manual, AES-256-GCM/Keystore con autenticación de credencial del dispositivo, escritura atómica, noBackup y borrado de clave. No se guarda audio ni se guarda automáticamente; pendiente validación de autenticación en API 29+. Si el bloqueo se modifica y la clave queda invalidada, puede requerir borrar la copia.

- Identificación dinámica textual opcional: dos hipótesis consistentes de ML Kit con umbral 0,8; corrección manual y etiqueta de duda. No equivale a detectar idioma acústico ni a diarizar una llamada.

- VoIP propio: canal TX de ASR independiente del RX, subtítulos del usuario y traducción al idioma del interlocutor si ambos modelos están preparados; omisión inicial por presión de recursos, sin traducir la salida sintética al ASR TX. Pendiente pruebas de eco y rendimiento.

- Voice Twin bridge: optional private HTTPS synthesis endpoint using the PC's explicitly enrolled own-voice profile, approved ES/EN messages, bearer token, no voice sample upload, return of bounded WAV to owned TX. No automatic reply and no on-device cloning model; untested end-to-end. Native Android implementation added later; see PocketTTS entry below.

- Whisper: módulo JNI/CMake opcional con whisper.cpp v1.7.6, importación local de modelos multilingües verificados por hash, detección acústica y transcripción de WAV autorizado de hasta 20 s. No es ASR streaming ni se integra aún en las pistas en vivo; compilación NDK y modelos no verificados.

- Core-Telecom: compilación experimental opt-in (androidx.core:core-telecom 1.0.0), registro de llamadas propias salientes al estar listo el relay, CallStyle, ruta y silencio del sistema. Si Telecom interrumpe o falla, se finaliza la llamada; no retención ni llamadas entrantes. Sin pruebas de compilación o dispositivos; la edición básica conserva su ruta de audio.

- WebRTC nativo opcional: cliente humano app-a-app en Activity visible, SDK 150.7871.01, señalización WSS SDP/ICE con invitaciones y límites, STUN propio opcional. No integra ASR ni voz sintética por falta de adaptador de pistas PCM verificado; no TURN, no pruebas físicas. El transporte PCM anterior conserva interpretación y síntesis.

- SIP: laboratorio web SIP.js con registro, llamadas humanas y respuesta manual entre extensiones 1001/1002 de centralita privada; plantillas PJSIP/DTLS-SRTP y acceso voluntario desde Android. Sin cliente SIP nativo, sin acceso a PSTN ni traducción de medios SIP; pendiente despliegue y validación.

- UI: recursos para 44 controles principales ES/EN/FR/DE/IT/PT según configuración del sistema. No es localización integral; textos avanzados permanecen en español. Revisión humana y accesibilidad pendientes.
- Release 0.3.0-alpha: compilación básica y integraciones opcionales separadas; no se ha verificado el APK, Android SDK/NDK ni los modelos físicos.

- Native own-voice enrollment and preview: optional PocketTTS English model via verified sherpa-onnx AAR; visible own-voice capture, encrypted PCM reference with device credential, bounded model ZIP, local synthesis. Experimental, no validated build/model/device.

### PocketTTS (0.3.0-alpha)
Adaptador opcional inglés, inscripción propia visible, referencia PCM cifrada con Keystore y desbloqueo por credencial, previsualización y selección explícita del proveedor local en el TX de llamadas propias. El código está integrado; no se ha compilado ni probado con el AAR/modelo en Android físico. Sin acceso a llamadas celulares ni respuesta autónoma.

## 0.4 — estabilidad y compatibilidad
- Lectura/escritura cancelable, timeout de espera VoIP, limitación de escritura en relay, acciones de notificación por sesión y protección contra resultados obsoletos del overlay.
- ASR con secuencias, reinicio al detectar discontinuidad, traducciones omitidas marcadas, dBFS de entrada. Las pérdidas son eventos y no necesariamente paquetes únicos.
- Redacción manual, revisión y síntesis por proveedor; voz genérica en 9 candidatos (en/es/fr/de/it/pt/zh-Hans/ja/ko), OpenVoice privado en 6 (en/es/fr/zh-Hans/ja/ko), PocketTTS inglés. Disponibilidad de voces/modelos no comprobada físicamente.
- Edición Lite sin Vosk/JNA, pantalla de compatibilidad, pruebas instrumentadas Android API 29 y 35 y control de alineación ELF/ZIP. La presencia de un motor no certifica que funcione. No se ha compilado Android aquí.

## 0.5 — nuevas integraciones experimentales
- Whisper presencial por fragmentos de hasta seis segundos, selección AUTO/Vosk/Whisper y detección acústica por fragmento; no ASR token-a-token ni diarización de identidad. Modelos y biblioteca nativa pendientes de validación física.
- Preferencias locales explícitas sin datos de conversación; subtítulos grandes y PiP vinculados a una sesión, sin captura de otras apps.
- SIP web: pistas propias local/remota, subtítulos autorizados con servidor privado ASR/MT. API de traducción textual, capacidades y sesiones acotadas con permisos, caducidad y revocación. CLI de administración y ejemplo de proxy privado. No despliegue real ni prueba PBX.
- WebRTC nativo con medios interpretados, síntesis SIP, internacionalización total, perfiles múltiples y beta instalable siguen pendientes. No se ha verificado build Android.

- Android: pantalla independiente de traducción con API propia, HTTPS, token temporal translate y aprobación por petición. No fallback automático ni historial enviado. Sin verificación de build o conexión real.

## 0.6 — offline estricto
- Variante sin permiso INTERNET (verificación de APK configurada en CI), sin APIs privadas ni VoIP/WebRTC, sin descargas ni proveedores de voz externos. Modelos importados/locales; comprobar caché de ML Kit al actualizar.
- Repertorio 33 frases × 6 idiomas y paquetes TSV temporales verificados; respuestas contextuales pretraducidas y marcado de coincidencia exacta. No traductor general sin modelos.
- Whisper directo al inglés de archivos y fragmentos presenciales; no genera texto original en ese modo. TXT/SRT local, límites, líneas sin traducir conservadas y exportación explícita de texto.
- Pendiente ejecución Android/NDK, pruebas en modo avión, revisión lingüística y de seguridad. Google Teléfono permanece manual.

### 0.6 — interpretación de llamadas propias
- RX/TX Vosk: traducción provisional local, limitada a una revisión vigente por dirección y a recursos FULL; originales definitivos preservados y estados de error separados del texto traducido. Traducciones definitivas y sugerencias en colas distintas. Selección RX AUTO/VOSK/WHISPER; Whisper opcional por bloques con detección de idioma y traducción directa a inglés, sin original en ese modo. Sin Whisper TX simultáneo.
- Revisión y síntesis autorizada de frases propias ya traducidas, y subtítulos provisionales en PiP. Medición del procesamiento tras cierre de frase Vosk o inicio de inferencia Whisper (no latencia extremo a extremo). Sin transmisión automática de texto provisional.
- Voz y señalización requieren red privada WSS, pero ASR/MT funcionan localmente con modelos preparados; no se llama a APIs privadas para subtítulos. Edición estricta sin INTERNET no realiza llamadas. No acceso al audio celular de Google Teléfono. Validación Android y dos dispositivos pendiente.

## 0.6.3 — interfaz
Rediseño de navegación, tema claro/oscuro compartido, acceso directo a modos de llamada, iconografía vectorial, tarjetas diferenciadas para interlocutor/usuario, controles de fin de llamada y ajustes centralizados. No amplía permisos ni modifica protocolos. Revisar visualización en dispositivo, tamaños de fuente y estados de sesión.

## 0.6.4 — permiso de superposición
La prueba física de 0.6.3 mostró el interruptor de superposición inhabilitado. Android 15+ puede restringir este ajuste tras instalación desde APK; otras políticas del dispositivo también pueden impedirlo. Se añade explicación, acceso explícito a Información de aplicación y al permiso, actualización del estado al volver y alternativa de traducción manual sin superposición. No se concede permiso automáticamente ni se accede al audio celular. La revisión en el dispositivo del usuario sigue pendiente.

## 0.6.5 — onboarding
Asistente inicial de cuatro pasos, permisos opcionales con comprobación al volver, selección de idiomas, preparación voluntaria de paquetes MT, motor ASR preferido y subtítulos/tono. Se persiste únicamente finalización del asistente y preferencias; no autorizaciones de sesión. Reabrir desde Ajustes. Se declara explícitamente el servicio presencial en el manifiesto offline para corregir el error ForegroundServiceType observado en CI. Validar build y prueba física.

- Alternativa PiP para traducción manual seleccionada: transferencia efímera en RAM, vista protegida, no superposición especial ni acceso al audio telefónico. Android puede impedir PiP; no edición de texto dentro de la ventana ni subtítulos celulares automáticos. Prueba física pendiente.

## 0.6.6 — guía de llamadas
Nueva pestaña Llamadas y ayuda: sistema SIM no traducido por la app, instrucciones de subtítulos/traducción del fabricante, modo manual PiP, prueba local de MT EN/ES y configuración guiada de modelos VoIP. Comprobación previa ASR/MT con aceptación expresa de conexión sin subtítulos si falta preparación. No implica recepción de llamadas públicas ni instalación de un relay. Sin permisos adicionales. Validación física pendiente.

## 0.6.10-alpha — subtítulos nativos y edición Full

Consulta [la matriz de aceptación y la evidencia de compilación](QA_NATIVE_CAPTION.md). El acceso autorizado a subtítulos del sistema y la traducción de una llamada SIM real siguen pendientes de verificación física.
