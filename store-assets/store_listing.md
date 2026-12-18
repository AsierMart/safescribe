# SafeScribe — Google Play Store Listing & Compliance Kit

- **Package / Application ID**: `com.asiermart.safescribe`
- **Category**: Productivity (Productividad)
- **Privacy Policy URL**: `https://asiermart.github.io/safescribe/privacy_policy.html`
- **Website URL**: `https://asiermart.github.io/safescribe/`
- **Developer Email**: `asierinternational@gmail.com`
- **Subscription Product ID**: `safescribe_pro`
  - **Base plan 1 (`monthly`)**: `6,99 €` / mes (auto-renewing, 1 month)
  - **Base plan 2 (`annual`)**: `39,99 €` / año (auto-renewing, 1 year) + Offer (`trial-7d`): **7 days free trial**

---

## Español (es-ES / Predeterminado)

### Nombre de la app (≤ 30 caracteres)
`SafeScribe: Graba y Transcribe`

### Descripción breve (≤ 80 caracteres)
`Grabadora anti-cortes con Whisper IA 100% offline. Exporta PDF, Word, MD y SRT.`

### Descripción completa (≤ 4000 caracteres)
Graba reuniones, clases, consultas médicas, vistas legales o entrevistas y obtén **transcripciones con IA 100 % offline en tu propio móvil**, sin subir ni un solo segundo de audio a la nube.

**Privacidad total para profesionales y estudiantes**
A diferencia de otras apps que envían tus audios confidenciales a servidores externos, **SafeScribe** ejecuta **Whisper Base INT8** directamente en tu dispositivo. Tus grabaciones nunca salen de tu teléfono, sin anuncios y sin rastreadores.

**Motor de grabación indestructible anti-cortes**
- **Guardado progresivo ADTS + fsync cada 2 segundos**: si te quedas sin batería o el teléfono se apaga de golpe, tu grabación se recupera automáticamente al volver a abrir la app.
- **Grabación en segundo plano**: sigue grabando con total estabilidad incluso con la pantalla apagada.
- **Pausa, reanudación y marcadores en vivo**: marca momentos clave durante una reunión o clase con un solo toque.

**Transcripción IA 100 % Offline y Búsqueda Instantánea**
- **Whisper Base INT8 integrado**: funciona sin conexión desde el primer minuto en **99 idiomas** (español, inglés, catalán, euskera, gallego, francés, alemán, portugués, italiano y más).
- **Marcas de tiempo interactivas**: toca cualquier frase de la transcripción o cualquier marcador para saltar al segundo exacto del audio (con control de velocidad 1x–2x).
- **Búsqueda global**: encuentra cualquier palabra, decisión o fecha en toda tu biblioteca de grabaciones al instante.
- **Importa audios externos**: transcribe offline notas de voz de WhatsApp, MP3, M4A, WAV u OGG compartiéndolos directamente con SafeScribe.

**Resúmenes y Exportación Profesional**
- **Resumen 100 % Offline automático**: extrae puntos clave, posibles tareas/acuerdos, preguntas y marcadores sin usar internet.
- **Resumen IA opcional (BYOK)**: desactivado por defecto; si quieres, puedes conectar tu propia API Key (OpenAI, Gemini o tu propio servidor Ollama en red local).
- **Exportación local en 1 toque**:
  - **PDF A4 paginado** listo para entregar o archivar
  - **Word (.docx)** editable nativo
  - **Markdown (.md)** listo para Notion y Obsidian
  - **Subtítulos (.srt)** para vídeo y edición
  - **Texto plano (.txt)** gratis y audio original

**Planes transparentes (sin anuncios)**
- **Gratis**: grabación anti-cortes ilimitada, 30 min/mes de transcripción Whisper Base offline, marcadores, carpetas y exportación TXT.
- **SafeScribe Pro**: prueba gratuita de 7 días (39,99 €/año o 6,99 €/mes) para transcripción offline ilimitada, importación de audios externos, búsqueda global, exportación PDF/Word/Markdown/SRT y resumen BYOK opcional.

---

## English (en-US)

### App Name (≤ 30 chars)
`SafeScribe: Offline AI Notes`

### Short Description (≤ 80 chars)
`Crash-safe voice recorder + 100% offline Whisper AI. Export PDF, Word, MD & SRT.`

### Full Description
Record meetings, lectures, medical consultations, legal sessions, or interviews and get **100% offline on-device AI transcriptions** without ever uploading confidential audio to external servers.

**Built for Privacy-First Professionals & Students**
SafeScribe runs **Whisper Base INT8** directly on your Android device — zero cloud uploads, zero ads, and zero third-party trackers.

**Crash-Safe Audio Engine**
- **Progressive ADTS + fsync flash protection**: even if your battery dies or your phone powers off unexpectedly, your recording is automatically recovered on next launch.
- **Background & screen-off recording**: reliable foreground recording with live waveform, pause/resume, and one-tap live bookmarks.

**100% Offline Whisper AI & Instant Search**
- **Built-in Whisper Base INT8**: works offline out of the box across **99 languages** with automatic language detection.
- **Interactive timestamps**: tap any sentence or bookmark to jump straight to that exact second of audio (1x–2x playback speed).
- **Global search**: search across all your transcripts and bookmarks in milliseconds.
- **Import external audio**: transcribe WhatsApp voice notes, MP3, M4A, WAV, and OGG files completely offline.

**Summaries & Pro Exports**
- **Instant 100% Offline Summary**: extracts key points, action items, questions, and saved bookmarks locally.
- **Optional BYOK AI Summary**: disabled by default — optionally connect your own OpenAI, Gemini, or local LAN Ollama endpoint.
- **Export locally**: Paginated **PDF**, native **Word (.docx)**, **Markdown (.md)** for Notion/Obsidian, **SRT subtitles**, and free **TXT**.

---

## Play Console Declarations Reference

### 1. Data Safety (Seguridad de los datos)
- **Does your app collect or share any of the required user data types?** → **No**
  - All audio, transcripts, bookmarks, and exports remain 100% on-device.
  - Subscriptions are handled solely by Google Play Billing.
  - Optional BYOK feature is user-initiated, disabled by default, and sends data only to the user's own chosen API key/server.
- **Privacy Policy URL**: `https://asiermart.github.io/safescribe/privacy_policy.html`

### 2. Foreground Service Permission (`FOREGROUND_SERVICE_MICROPHONE`)
- **Use case**: Audio recording (Voice recorder / Meeting & lecture note-taker).
- **Justification**: SafeScribe records user-initiated meetings, classes, and consultations continuously using a crash-safe AAC-LC ADTS recorder so users can lock their screen or take notes in another app without losing audio. A persistent notification with Pause and Stop controls is shown for the entire duration of the recording.

### 3. App Access (Acceso a aplicaciones)
- All core features (recording, offline transcription up to 30 min/mo, playback, bookmarks, TXT export) are accessible without login or account creation. No credentials required.

### 4. Ads (Anuncios)
- **No, my app does not contain ads.**

### 5. Content Rating (Clasificación de contenido)
- Utility / Productivity app — PEGI 3 / Everyone (no violence, no user-generated public content, no location sharing, no ads).
