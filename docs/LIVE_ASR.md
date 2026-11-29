# Laboratorio ASR presencial

Esta implementación experimental utiliza Vosk 0.3.75 y JNA 5.18.1 en vez de sherpa-onnx como primer runtime de reconocimiento continuo. No es un adaptador de telefonía.

- Catálogo ampliado a 15 idiomas candidatos: en, es, fr, de, it, pt, zh-Hans, ru, ja, hi, tr, nl, pl, fa y vi. Modelos exactos y versiones en VoskModels.kt, contrastados con el catálogo oficial Apache 2.0. No se incluyen pesos ni hashes inventados. Revisar licencia y medir exactitud por idioma antes de distribuir. El selector solo muestra estos candidatos.
- Fuente: https://alphacephei.com/vosk/models
- Runtime: https://github.com/alphacep/vosk-api
- Descarga el archivo oficial, verifica procedencia y SHA-256 por un canal de confianza. Importa el ZIP. El hash suministrado detecta cambios respecto de ese valor, no prueba identidad del editor; falta catálogo propio firmado.
- El importador restringe nombres, rutas, tamaños y número de entradas; valida que el runtime abre el modelo, activa solo un directorio completo y no reemplaza un modelo existente.
- En la app, prepara los paquetes ML Kit de origen y destino, entra en modo presencial, abre el laboratorio y autoriza la sesión visible.
- El servicio de micrófono inicia únicamente mediante acción del usuario. Mantiene PCM en RAM, cola de hasta 100 frames, ASR Vosk y una cola acotada de traducciones finales. El texto se conserva en RAM hasta 12 turnos.
- No se solicita acceso a llamadas. AudioManager MODE_NORMAL y comprobación de grabación silenciada son guardas adicionales, no un detector infalible de llamadas. Solo usar en conversaciones presenciales.
- Detener desde app o notificación cancela sesión y limpia UI; no se guarda audio. No hay reanudación tras muerte de proceso.
- Medir latencia, cola, batería, CPU, compatibilidad de ABI, 16 KB de páginas y comportamiento Android 10+ antes de producción.
