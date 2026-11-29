# Laboratorio VoIP de dos instancias

No sustituye Google Teléfono y no conecta con la red telefónica pública. Se eligió un transporte experimental WSS + PCM de 16 kHz para comprobar pistas propias, subtítulos y traducción sin depender de un proveedor SIP. No es WebRTC ni una solución de producción.

1. Desplegar backend/relay.py detrás de TLS con certificado de confianza, un único proceso, sin logs de cabeceras ni medios. El puerto HTTP del contenedor no debe ser público.
2. En ambos Android, preparar permisos y modelos de traducción. Para ASR de interlocutor de cualquiera de los 15 idiomas candidatos, importar el modelo Vosk correspondiente mediante el laboratorio presencial.
3. En modo VoIP abrir el laboratorio, introducir el mismo endpoint wss://servidor, generar código nuevo en un dispositivo y compartirlo en privado con el otro. Ambos participantes autorizan micrófono y tratamiento.
4. Al estar ambos conectados se activa audio local y remoto en la propia app. Solo RX entra al ASR del interlocutor. La traducción y sugerencias no bloquean la llamada; no se transmite texto generado.
5. Silenciar afecta al envío, no desactiva el micrófono del sistema. Colgar termina audio, claves y estado de UI; la llamada puede continuar al abandonar la Activity mediante servicio visible; colgar desde notificación o cerrar la tarea la detiene. Android puede terminar el proceso.

Seguridad: TLS normal sin excepciones, invitación aleatoria de 256 bits, autenticación derivada distinta de la clave de medios, AES-GCM con nonce por emisor y secuencia, rechazo de replay y frames incorrectos. El relay no recibe el código de invitación ni descifra PCM. El protocolo es nuevo y no ha sido auditado; no usar para comunicaciones sensibles. Falta autenticación de identidad, defensa de DoS distribuido, negociación de códec, jitter buffer adaptativo, TURN, reconexión, telecom, Bluetooth certificado, cifrado con secreto hacia adelante y pruebas de red reales. El alcance actual es laboratorio con servicio de micrófono visible iniciado desde la pantalla autorizada; continuidad en segundo plano pendiente de pruebas físicas. No afirmar cumplimiento de seguridad o rendimiento hasta verificarlo.

### Salida sintetizada (experimental)
En ES/EN puede revisarse y editarse una sugerencia de voz genérica local. La confirmación explícita incluye aviso al interlocutor, que también se lee en voz alta. El texto se convierte a WAV PCM16 temporal, se normaliza a 16 kHz, y se sustituye el TX humano sin reproducir por altavoz. La cola se limita a 20 s, se limpia al cancelar/silenciar/colgar/salir de Activity. El audio previamente enviado no se puede retirar. No es clonación vocal ni inyección en telefonía del sistema. Validar proveedores TTS, tráfico y temporales antes de uso real.

## 0.4 draft and stream changes
Manual drafts can be written in the user's language, translated locally and reviewed before transmission even when no ASR suggestion exists. Generic TTS candidates: EN/ES/FR/DE/IT/PT/ZH-Hans/JA/KO (installed offline voices required); private OpenVoice candidates: EN/ES/FR/ZH-Hans/JA/KO. PocketTTS remains English. Never send without approval. Frame sequence gaps reset ASR; omitted translations are explicitly marked. dBFS is uncalibrated relative level, not physical sound pressure. All new Android paths require device verification.
