package com.safescribe.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.safescribe.app.BuildConfig
import com.safescribe.app.billing.SubscriptionUiState
import com.safescribe.app.data.AppSettings
import com.safescribe.app.data.SettingsRepository
import com.safescribe.app.summary.ByokConfig
import com.safescribe.app.summary.ByokProvider
import com.safescribe.app.ui.theme.IndigoPro
import com.safescribe.app.ui.theme.OutlineSubtle
import com.safescribe.app.ui.theme.SurfaceDark
import com.safescribe.app.ui.theme.SurfaceElevated
import com.safescribe.app.ui.theme.TealPrimary
import com.safescribe.app.ui.theme.TealSoft
import com.safescribe.app.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    settings: AppSettings,
    subscription: SubscriptionUiState,
    onLanguageSelected: (String) -> Unit,
    onAutoTranscribeChanged: (Boolean) -> Unit,
    onSaveByok: (ByokConfig) -> Unit,
    onOpenPaywall: () -> Unit,
    onRestorePurchases: () -> Unit,
    onToggleDebugPro: (Boolean) -> Unit
) {
    var byokEnabled by remember(settings.byok.enabled) { mutableStateOf(settings.byok.enabled) }
    var byokProvider by remember(settings.byok.provider) { mutableStateOf(settings.byok.provider) }
    var byokApiKey by remember(settings.byok.apiKey) { mutableStateOf(settings.byok.apiKey) }
    var byokModel by remember(settings.byok.model) { mutableStateOf(settings.byok.model) }
    var byokEndpoint by remember(settings.byok.customEndpoint) { mutableStateOf(settings.byok.customEndpoint) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Subscription / Quota Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (subscription.isPro) TealSoft else SurfaceDark
            ),
            border = BorderStroke(1.dp, if (subscription.isPro) TealPrimary else OutlineSubtle)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.WorkspacePremium,
                        contentDescription = null,
                        tint = TealPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                    Column {
                        Text(
                            text = if (subscription.isPro) "SafeScribe Pro Activo" else "SafeScribe Gratis",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = if (subscription.isPro) {
                                "Transcripción offline ilimitada · PDF/Word/MD/SRT · Búsqueda global"
                            } else {
                                "${subscription.freeUsedMinutes} / ${subscription.freeLimitMinutes} min de IA offline usados este mes"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                if (!subscription.isPro) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = {
                            (subscription.freeSecondsUsedThisMonth.toFloat() /
                                subscription.freeSecondsLimitPerMonth.toFloat()).coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        color = TealPrimary
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onOpenPaywall,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TealPrimary)
                        ) {
                            Text("Ver planes Pro (7d gratis)")
                        }
                        OutlinedButton(
                            onClick = onRestorePurchases,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Restaurar")
                        }
                    }
                } else {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRestorePurchases,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Sincronizar con Google Play")
                    }
                }
            }
        }

        // Whisper Local AI Settings
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, OutlineSubtle)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Motor IA Offline (Whisper Base INT8)", style = MaterialTheme.typography.titleMedium)

                Text(
                    text = "Idioma de transcripción",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsRepository.SUPPORTED_LANGUAGES.forEach { (code, label) ->
                        FilterChip(
                            selected = settings.languageCode == code,
                            onClick = { onLanguageSelected(code) },
                            label = { Text(label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Transcribir al finalizar grabación", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Inicia Whisper automáticamente al pulsar Detener",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.autoTranscribeOnStop,
                        onCheckedChange = onAutoTranscribeChanged
                    )
                }
            }
        }

        // Optional BYOK AI Summary (Disabled by default)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
            border = BorderStroke(1.dp, IndigoPro.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = IndigoPro)
                        Column {
                            Text("Resumen IA opcional (BYOK)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Desactivado por defecto. Usa tu propia API Key o tu Ollama en red local.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                    Switch(
                        checked = byokEnabled,
                        onCheckedChange = { enabled ->
                            byokEnabled = enabled
                            onSaveByok(
                                ByokConfig(
                                    enabled = enabled,
                                    provider = byokProvider,
                                    apiKey = byokApiKey,
                                    model = byokModel,
                                    customEndpoint = byokEndpoint
                                )
                            )
                        }
                    )
                }

                if (byokEnabled) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ByokProvider.entries.forEach { provider ->
                            FilterChip(
                                selected = byokProvider == provider,
                                onClick = {
                                    byokProvider = provider
                                    byokModel = provider.defaultModel
                                },
                                label = { Text(provider.displayName) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = byokApiKey,
                        onValueChange = { byokApiKey = it },
                        label = {
                            Text(
                                if (byokProvider == ByokProvider.CUSTOM_OPENAI) "API Key (opcional en Ollama)"
                                else "Tu API Key (${byokProvider.displayName})"
                            )
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = byokModel,
                        onValueChange = { byokModel = it },
                        label = { Text("Modelo") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (byokProvider == ByokProvider.CUSTOM_OPENAI) {
                        OutlinedTextField(
                            value = byokEndpoint,
                            onValueChange = { byokEndpoint = it },
                            label = { Text("Endpoint compatible OpenAI") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Button(
                        onClick = {
                            onSaveByok(
                                ByokConfig(
                                    enabled = byokEnabled,
                                    provider = byokProvider,
                                    apiKey = byokApiKey,
                                    model = byokModel,
                                    customEndpoint = byokEndpoint
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPro)
                    ) {
                        Text("Guardar configuración BYOK")
                    }
                }
            }
        }

        // Privacy Architecture Guarantee Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
            border = BorderStroke(1.dp, TealPrimary.copy(alpha = 0.25f))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = TealPrimary)
                    Text("Garantía de Privacidad Local", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "• Grabación progresiva AAC-LC ADTS con fsync cada 2 segundos en almacenamiento privado.\n" +
                        "• Transcripción 100% on-device con Whisper Base INT8 (ONNX Runtime).\n" +
                        "• Sin anuncios, sin trackers y sin subir ningún audio a servidores externos.\n" +
                        "• Solo se envía texto si tú activas manualmente BYOK con tu propia API Key.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }

        // Strictly DEBUG-only helper — completely stripped in Release builds for Play Store compliance
        if (BuildConfig.DEBUG) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("DEBUG: Simular suscripción Pro", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Solo visible en compilaciones debug locales (eliminado en release).",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = subscription.debugOverrideActive,
                        onCheckedChange = onToggleDebugPro
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
