# Matriz de implementación v6.0
| Área | Estado |
|---|---|
| Google Teléfono | Panel manual opcional; no audio remoto |
| Texto local y catálogo | Motor ML Kit, 30 etiquetas; pendiente prueba física |
| Multidestino y plantillas | Integrados en Compose; pendiente validación por idioma |
| Detección de idioma | Identificación textual; confirmación manual |
| TTS genérico | Previsualización local condicionada a voz instalada; no inyección |
| VoIP / SIP / PSTN | Prototipo app a app con relay WSS y PCM cifrado, sin WebRTC/SIP/Core-Telecom/PSTN; no probado entre dos teléfonos |
| Dictado local | SpeechRecognizer on-device API 31+ en primer plano, disponibilidad condicionada al dispositivo |
| ASR streaming / VAD | Laboratorio presencial Vosk con 15 modelos candidatos con PCM acotado y finales; requiere modelos oficiales importados, pendiente validación; otros idiomas y VAD externo pendientes |
| Segundo plano | Overlay manual de mejor esfuerzo y FGS microphone presencial explícito; notificación de detención, sin reinicio automático; pendiente prueba física |
| Voice Twin | Política de aprobación Android y laboratorio PC OpenVoice V2 con perfil cifrado y preview; modelos externos no probados; sin inyección de voz ni alta Android |
| IA local generativa | Adaptador Gemini Nano opcional de compilación (beta2), borradores ES/EN visibles y validación heurística; sin verificación de compilación/dispositivo. Edición básica: plantillas |
| Calidad | Pruebas JVM propuestas; no métricas de rendimiento medidas |
| Publicación | No lista; revisar licencias, Play y RGPD |

No introducir permisos privilegiados ni soluciones de accesibilidad para interceptar llamadas. No simular capacidades de audio. Los objetivos p95/RTF de la especificación son metas, no resultados.

## Siguiente puerta de entrega
- Compilar, lint y probar en Android 10–35; auditar el manifiesto combinado.
- Verificar los 30 idiomas, descarga/borrado y traducción en modo avión.
- Probar revocación del overlay, rotación, pantalla bloqueada, texto compartido, cancelación y ausencia de texto en logs.
- Validar calidad humana, traducciones de cifras/negaciones, RTL y accesibilidad.
- Integrar ASR local mediante un modelo con licencia verificada. Validar el prototipo app a app y migrar a WebRTC/SIP/Core-Telecom con proveedor autorizado para telefonía pública.
- Incorporar un servicio visible para sesiones de audio autorizadas y probar rutas Bluetooth y fallo de proceso.
- Elegir motor Voice Twin, confirmar licencias, alta de voz propia cifrada, revisión y aviso al interlocutor, interrupción y revocación.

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

- Voice Twin bridge: optional private HTTPS synthesis endpoint using the PC's explicitly enrolled own-voice profile, approved ES/EN messages, bearer token, no voice sample upload, return of bounded WAV to owned TX. No automatic reply and no on-device cloning model; untested end-to-end. Native Android enrollment/Keystore profile and inference remain pending.

- Whisper: módulo JNI/CMake opcional con whisper.cpp v1.7.6, importación local de modelos multilingües verificados por hash, detección acústica y transcripción de WAV autorizado de hasta 20 s. No es ASR streaming ni se integra aún en las pistas en vivo; compilación NDK y modelos no verificados.

- Core-Telecom: compilación experimental opt-in (androidx.core:core-telecom 1.0.0), registro de llamadas propias salientes al estar listo el relay, CallStyle, ruta y silencio del sistema. Si Telecom interrumpe o falla, se finaliza la llamada; no retención ni llamadas entrantes. Sin pruebas de compilación o dispositivos; la edición básica conserva su ruta de audio.

- WebRTC nativo opcional: cliente humano app-a-app en Activity visible, SDK 150.7871.01, señalización WSS SDP/ICE con invitaciones y límites, STUN propio opcional. No integra ASR ni voz sintética por falta de adaptador de pistas PCM verificado; no TURN, no pruebas físicas. El transporte PCM anterior conserva interpretación y síntesis.

- SIP: laboratorio web SIP.js con registro, llamadas humanas y respuesta manual entre extensiones 1001/1002 de centralita privada; plantillas PJSIP/DTLS-SRTP y acceso voluntario desde Android. Sin cliente SIP nativo, sin acceso a PSTN ni traducción de medios SIP; pendiente despliegue y validación.

- UI: recursos para 44 controles principales ES/EN/FR/DE/IT/PT según configuración del sistema. No es localización integral; textos avanzados permanecen en español. Revisión humana y accesibilidad pendientes.
- Release 0.3.0-alpha: compilación básica y cuatro integraciones opcionales separadas; no se ha verificado el APK, Android SDK/NDK ni los modelos físicos.

- Native own-voice enrollment and preview: optional PocketTTS English model via verified sherpa-onnx AAR; visible own-voice capture, encrypted PCM reference with device credential, bounded model ZIP, local synthesis. Experimental, no validated build/model/device.

### PocketTTS (0.3.0-alpha)
Adaptador opcional inglés, inscripción propia visible, referencia PCM cifrada con Keystore y desbloqueo por credencial, previsualización y selección explícita del proveedor local en el TX de llamadas propias. El código está integrado; no se ha compilado ni probado con el AAR/modelo en Android físico. Sin acceso a llamadas celulares ni respuesta autónoma.
