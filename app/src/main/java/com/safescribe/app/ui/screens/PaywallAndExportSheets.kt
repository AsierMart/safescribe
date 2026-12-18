package com.safescribe.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.safescribe.app.R
import com.safescribe.app.billing.PurchaseOption
import com.safescribe.app.billing.SubscriptionUiState
import com.safescribe.app.export.ExportFormat
import com.safescribe.app.ui.theme.BookmarkAmber
import com.safescribe.app.ui.theme.BookmarkAmberSoft
import com.safescribe.app.ui.theme.IndigoPro
import com.safescribe.app.ui.theme.OutlineSubtle
import com.safescribe.app.ui.theme.SurfaceDark
import com.safescribe.app.ui.theme.SurfaceElevated
import com.safescribe.app.ui.theme.TealPrimary
import com.safescribe.app.ui.theme.TealSoft
import com.safescribe.app.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallBottomSheet(
    state: SubscriptionUiState,
    reason: String?,
    onDismiss: () -> Unit,
    onPurchase: (PurchaseOption) -> Unit,
    onRestore: () -> Unit
) {
    var selectedOption by remember { mutableStateOf(PurchaseOption.ANNUAL) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    imageVector = Icons.Rounded.WorkspacePremium,
                    contentDescription = null,
                    tint = TealPrimary,
                    modifier = Modifier.size(30.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.paywall_title),
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = stringResource(R.string.paywall_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            if (!reason.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = BookmarkAmberSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = reason,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BookmarkAmber
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            val perks = listOf(
                stringResource(R.string.paywall_perk_1),
                stringResource(R.string.paywall_perk_2),
                stringResource(R.string.paywall_perk_3),
                stringResource(R.string.paywall_perk_4),
                stringResource(R.string.paywall_perk_5)
            )
            perks.forEach { perk ->
                Row(
                    modifier = Modifier.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = TealPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(text = perk, style = MaterialTheme.typography.bodyMedium)
                }
            }

            Spacer(Modifier.height(14.dp))

            // 1. Annual Plan (Recommended)
            PlanOptionCard(
                title = stringResource(R.string.plan_annual_title),
                price = "${state.annualPrice}/yr",
                subtitle = if (state.hasAnnualFreeTrial) {
                    stringResource(R.string.plan_annual_trial_sub)
                } else {
                    stringResource(R.string.plan_annual_sub)
                },
                badge = stringResource(R.string.plan_annual_badge),
                badgeColor = TealPrimary,
                selected = selectedOption == PurchaseOption.ANNUAL,
                onClick = { selectedOption = PurchaseOption.ANNUAL }
            )

            Spacer(Modifier.height(8.dp))

            // 2. Lifetime One-Time License (INAPP - 69,99 €)
            PlanOptionCard(
                title = stringResource(R.string.plan_lifetime_title),
                price = state.lifetimePrice,
                subtitle = stringResource(R.string.plan_lifetime_sub),
                badge = stringResource(R.string.plan_lifetime_badge),
                badgeColor = IndigoPro,
                selected = selectedOption == PurchaseOption.LIFETIME,
                onClick = { selectedOption = PurchaseOption.LIFETIME }
            )

            Spacer(Modifier.height(8.dp))

            // 3. Monthly Plan (6,99 €/mo)
            PlanOptionCard(
                title = stringResource(R.string.plan_monthly_title),
                price = "${state.monthlyPrice}/mo",
                subtitle = stringResource(R.string.plan_monthly_sub),
                badge = null,
                badgeColor = TealPrimary,
                selected = selectedOption == PurchaseOption.MONTHLY,
                onClick = { selectedOption = PurchaseOption.MONTHLY }
            )

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = { onPurchase(selectedOption) },
                enabled = !state.isPurchasing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = TealPrimary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                val ctaLabel = when {
                    selectedOption == PurchaseOption.LIFETIME -> stringResource(R.string.cta_unlock_lifetime)
                    selectedOption == PurchaseOption.ANNUAL && state.hasAnnualFreeTrial -> stringResource(R.string.cta_start_trial)
                    else -> stringResource(R.string.cta_activate_pro)
                }
                Text(
                    text = ctaLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                    Text(
                        text = stringResource(R.string.privacy_footer),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
                TextButton(onClick = onRestore) {
                    Text(stringResource(R.string.action_restore_purchase))
                }
            }
        }
    }
}

@Composable
private fun PlanOptionCard(
    title: String,
    price: String,
    subtitle: String,
    badge: String?,
    badgeColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) TealSoft else SurfaceElevated
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) TealPrimary else OutlineSubtle
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    if (badge != null) {
                        Surface(
                            color = badgeColor,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = badge,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = price,
                style = MaterialTheme.typography.titleLarge,
                color = if (selected) TealPrimary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBottomSheet(
    isPro: Boolean,
    hasTranscript: Boolean,
    onDismiss: () -> Unit,
    onSelectFormat: (ExportFormat) -> Unit,
    onShareAudio: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.export_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.export_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            Spacer(Modifier.height(4.dp))

            if (hasTranscript) {
                ExportRow(
                    icon = Icons.Rounded.PictureAsPdf,
                    title = "PDF (.pdf)",
                    subtitle = "A4 paginated · Summary, bookmarks & timestamps",
                    locked = !isPro,
                    onClick = { onSelectFormat(ExportFormat.PDF) }
                )
                ExportRow(
                    icon = Icons.Rounded.Description,
                    title = "Word / Docs (.docx)",
                    subtitle = "Native editable OpenXML document",
                    locked = !isPro,
                    onClick = { onSelectFormat(ExportFormat.DOCX) }
                )
                ExportRow(
                    icon = Icons.AutoMirrored.Rounded.TextSnippet,
                    title = "Markdown (.md)",
                    subtitle = "Notion & Obsidian ready with YAML frontmatter",
                    locked = !isPro,
                    onClick = { onSelectFormat(ExportFormat.MARKDOWN) }
                )
                ExportRow(
                    icon = Icons.Rounded.Subtitles,
                    title = "SubRip Subtitles (.srt)",
                    subtitle = "Ready for video editors, YouTube & CapCut",
                    locked = !isPro,
                    onClick = { onSelectFormat(ExportFormat.SRT) }
                )
                ExportRow(
                    icon = Icons.AutoMirrored.Rounded.TextSnippet,
                    title = "Plain Text (.txt)",
                    subtitle = "Free · Universal text format",
                    locked = false,
                    onClick = { onSelectFormat(ExportFormat.TXT) }
                )
            }

            ExportRow(
                icon = Icons.Rounded.AudioFile,
                title = "Audio (.aac / original)",
                subtitle = "Complete crash-safe audio file",
                locked = false,
                onClick = onShareAudio
            )

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ExportRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    locked: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
        border = BorderStroke(1.dp, OutlineSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = TealPrimary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
            if (locked) {
                Icon(Icons.Rounded.Lock, contentDescription = "Pro", tint = BookmarkAmber, modifier = Modifier.size(18.dp))
            }
        }
    }
}
