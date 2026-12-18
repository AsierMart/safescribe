package com.safescribe.app.summary

import com.safescribe.app.storage.SessionCategory
import com.safescribe.app.storage.TranscriptDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

enum class ByokProvider(val id: String, val displayName: String, val defaultModel: String, val defaultEndpoint: String) {
    OPENAI(
        id = "OPENAI",
        displayName = "OpenAI",
        defaultModel = "gpt-4o-mini",
        defaultEndpoint = "https://api.openai.com/v1/chat/completions"
    ),
    GEMINI(
        id = "GEMINI",
        displayName = "Google Gemini",
        defaultModel = "gemini-2.5-flash",
        defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta/models"
    ),
    CUSTOM_OPENAI(
        id = "CUSTOM_OPENAI",
        displayName = "Compatible OpenAI / Ollama LAN",
        defaultModel = "llama3.1",
        defaultEndpoint = "http://192.168.1.10:11434/v1/chat/completions"
    );

    companion object {
        fun fromId(id: String?): ByokProvider =
            entries.firstOrNull { it.id == id } ?: OPENAI
    }
}

data class ByokConfig(
    val enabled: Boolean = false,
    val provider: ByokProvider = ByokProvider.OPENAI,
    val apiKey: String = "",
    val model: String = ByokProvider.OPENAI.defaultModel,
    val customEndpoint: String = ByokProvider.CUSTOM_OPENAI.defaultEndpoint
)

/**
 * Optional Bring-Your-Own-Key (BYOK) AI Summary client.
 * Disabled by default: SafeScribe NEVER makes any network call unless the user explicitly enables
 * BYOK in Settings, provides their own API key/endpoint, and taps "Generate AI Summary".
 */
object ByokSummaryClient {

    suspend fun generateSummary(
        config: ByokConfig,
        category: SessionCategory,
        title: String,
        transcript: TranscriptDocument
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.enabled) { "El resumen IA (BYOK) está desactivado en Ajustes." }
            if (config.provider != ByokProvider.CUSTOM_OPENAI) {
                require(config.apiKey.isNotBlank()) { "Introduce tu API Key en Ajustes." }
            }

            val prompt = buildPrompt(category, title, transcript)
            when (config.provider) {
                ByokProvider.OPENAI -> callOpenAiCompatible(
                    endpoint = ByokProvider.OPENAI.defaultEndpoint,
                    apiKey = config.apiKey.trim(),
                    model = config.model.trim().ifEmpty { ByokProvider.OPENAI.defaultModel },
                    prompt = prompt
                )
                ByokProvider.CUSTOM_OPENAI -> callOpenAiCompatible(
                    endpoint = config.customEndpoint.trim().ifEmpty { ByokProvider.CUSTOM_OPENAI.defaultEndpoint },
                    apiKey = config.apiKey.trim(),
                    model = config.model.trim().ifEmpty { ByokProvider.CUSTOM_OPENAI.defaultModel },
                    prompt = prompt
                )
                ByokProvider.GEMINI -> callGemini(
                    apiKey = config.apiKey.trim(),
                    model = config.model.trim().ifEmpty { ByokProvider.GEMINI.defaultModel },
                    prompt = prompt
                )
            }
        }
    }

    private fun buildPrompt(
        category: SessionCategory,
        title: String,
        transcript: TranscriptDocument
    ): String {
        val roleHint = when (category) {
            SessionCategory.MEETING -> "Crea un acta ejecutiva clara: Resumen, Decisiones clave, Tareas y responsables, y Riesgos/Preguntas abiertas."
            SessionCategory.CLASS -> "Crea apuntes de estudio estructurados: Resumen general, Conceptos clave explicados, Fechas/fórmulas importantes y Preguntas de repaso."
            SessionCategory.CONSULTATION -> "Crea un resumen profesional y estructurado para consulta confidencial: Motivo, Puntos tratados, Observaciones y Próximos pasos."
            SessionCategory.INTERVIEW -> "Resume la entrevista: Perfil/tema, Citas más relevantes, Conclusiones y Puntos de seguimiento."
            SessionCategory.NOTE -> "Organiza esta nota de voz en puntos claros, ideas principales y lista de tareas."
        }
        val body = transcript.segments.joinToString("\n") { seg ->
            "[${OfflineExtractiveSummarizer.formatMmSs(seg.startMs)}] ${seg.text}"
        }.take(28_000)

        return """
            Eres un asistente profesional de documentación. Responde en el mismo idioma de la transcripción.
            Título: $title
            Instrucciones: $roleHint
            Usa formato Markdown limpio con viñetas. No inventes datos que no aparezcan en el texto.

            Transcripción:
            $body
        """.trimIndent()
    }

    private fun callOpenAiCompatible(
        endpoint: String,
        apiKey: String,
        model: String,
        prompt: String
    ): String {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (apiKey.isNotEmpty()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.2)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", prompt)
                        }
                    )
                }
            )
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
        val responseText = readResponseOrThrow(conn)
        val json = JSONObject(responseText)
        val content = json.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
            .trim()
        require(content.isNotEmpty()) { "Respuesta vacía del proveedor IA" }
        return content
    }

    private fun callGemini(apiKey: String, model: String, prompt: String): String {
        val endpoint = "${ByokProvider.GEMINI.defaultEndpoint}/$model:generateContent?key=$apiKey"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put(
                                "parts",
                                JSONArray().apply {
                                    put(JSONObject().apply { put("text", prompt) })
                                }
                            )
                        }
                    )
                }
            )
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
        val responseText = readResponseOrThrow(conn)
        val json = JSONObject(responseText)
        val text = json.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
            .trim()
        require(text.isNotEmpty()) { "Respuesta vacía de Gemini" }
        return text
    }

    private fun readResponseOrThrow(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val body = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        if (code !in 200..299) {
            throw IllegalStateException("HTTP $code: ${body.take(220)}")
        }
        return body
    }
}
