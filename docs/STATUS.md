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
| ASR streaming / VAD | Laboratorio presencial Vosk en/es con PCM acotado y finales; requiere modelos oficiales importados, pendiente validación; otros idiomas y VAD externo pendientes |
| Segundo plano | Overlay manual de mejor esfuerzo y FGS microphone presencial explícito; notificación de detención, sin reinicio automático; pendiente prueba física |
| Voice Twin | Política de aprobación Android y laboratorio PC OpenVoice V2 con perfil cifrado y preview; modelos externos no probados; sin inyección de voz ni alta Android |
| IA local generativa | No implementada; plantillas deterministas |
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
