# SafeScribe — Grabadora Anti-Cortes + Transcripción IA 100% Offline

Aplicación Android nativa (**Kotlin + Jetpack Compose + ONNX Runtime**) que combina el motor de grabación progresiva anti-cortes de **SafeRecord** con **Whisper Base INT8 on-device** para grabar y transcribir reuniones, clases, consultas y entrevistas **100% offline** sin subir audios a servidores externos.

## Características clave

- **Motor de grabación indestructible**: AAC-LC con cabeceras ADTS (7 bytes por trama), volcado forzado `fsync` a memoria flash cada 2 s, rotación por bloques, pausa/reanudación, grabación con pantalla apagada (`ForegroundService` micrófono + `WakeLock`) y recuperación automática tras apagado brusco.
- **Whisper Base INT8 100% Offline**: Empaquetado en `app/src/main/assets/whisper/` (`base-encoder.int8.onnx` + `base-decoder.int8.onnx` + `base-tokens.txt`) ejecutado sobre `com.microsoft.onnxruntime:onnxruntime-android:1.22.0` (compatible con páginas de memoria de 16 kB, sin NDK).
- **Marcadores en vivo y Carpetas**: Etiquetas de categoría (`Reunión`, `Clase`, `Consulta`, `Entrevista`, `Nota`) y marcadores en tiempo real durante la grabación o reproducción.
- **Importación de audios externos**: Transcribe offline notas de voz de WhatsApp, MP3, M4A, WAV, OGG/OPUS o archivos compartidos desde otras apps (`ACTION_SEND`).
- **Búsqueda y saltos al segundo exacto**: Búsqueda en sesión y búsqueda global en todas las grabaciones y marcadores; tocar cualquier fragmento o resultado salta directamente a ese segundo del audio.
- **Resúmenes**:
  - **Resumen 100% Offline** automático (puntos clave, tareas/acuerdos, preguntas y marcadores).
  - **Resumen IA opcional (BYOK)** desactivado por defecto: permite usar tu propia API Key de OpenAI, Google Gemini o un servidor local Ollama en LAN.
- **Exportación profesional local**: PDF paginado A4, Word (`.docx`), Markdown (`.md`), Subtítulos SubRip (`.srt`), Texto plano (`.txt`) y audio original.

## Monetización (Google Play Billing v8 · Sin anuncios ni trackers)

- **Gratis**: Grabación anti-cortes ilimitada, 30 min/mes de transcripción Whisper Base offline, marcadores, carpetas y exportación `.txt`.
- **SafeScribe Pro**:
  - Producto de suscripción en Google Play Console: **`safescribe_pro`**
  - Plan base mensual (`monthly`): **6,99 €/mes**
  - Plan base anual (`annual`): **39,99 €/año** (con oferta de **7 días de prueba gratuita**)

## Compilación y verificación

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug bundleRelease
```

Para firmar el `.aab` de producción, añade `keystore.properties` (gitignored) en la raíz del proyecto con `storeFile`, `storePassword`, `keyAlias` y `keyPassword`.
