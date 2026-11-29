# Call Interpreter

Android 10+ · Kotlin / Compose · alpha 0.1.0

Implementación incremental de la especificación v6.0 (29/11/2026). **No es una versión final ni un marcador telefónico.** Google Teléfono conserva la llamada; Android no concede su audio remoto a esta app.

## Funciones de esta entrega
- Traducción de texto mediante ML Kit en el dispositivo, catálogo de 30 idiomas, paquetes bajo demanda.
- Respuestas bilingües por plantillas, traducción desde el original, avisos de discrepancia de cifras.
- Arquitectura de capacidades y autorizaciones de voz, invalidación de revisiones, pruebas unitarias.
- La interfaz y adaptadores se incorporan en el mismo desarrollo; véase docs/STATUS.md.

## Compilación
Android Studio con JDK 17, Android SDK 35 y Gradle 8.9. Ejecutar:
```sh
gradle :core:test :app:lintDebug :app:assembleDebug
```
No hay APK firmado ni resultados de pruebas físicas todavía. Versiones fijadas como base de desarrollo, no como certificación de Play.

## Privacidad
Sin backend de contenido, sin historial persistente, sin lectura de audio celular, sin envío automático. Las descargas de modelos requieren red y decisión explícita. Los participantes deben ser informados y autorizar el tratamiento aplicable.
