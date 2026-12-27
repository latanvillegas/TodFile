package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.fs.FileTypeClassifier
import com.example.core.fs.PackageBadge
import com.example.core.fs.PackageBadgeResolver
import com.example.core.fs.PackageBadgeTone
import com.example.core.fs.PackageFormat
import com.example.core.fs.PackageInspectionSummary
import com.example.core.fs.PackageInstallRelation
import com.example.data.MediaThumbnailLoader
import com.example.service.InstallSessionState
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.LocalTodFilesColors
import com.example.ui.theme.TodFilesColors
import com.example.ui.theme.TodFilesRadius

fun packageBadgeLabelRes(badge: PackageBadge): Int = when (badge) {
    PackageBadge.SPLIT -> R.string.pkg_badge_split
    PackageBadge.SYSTEM -> R.string.pkg_badge_system
    PackageBadge.SYSTEM_UPDATED -> R.string.pkg_badge_system_updated
    PackageBadge.DISABLED -> R.string.pkg_badge_disabled
    PackageBadge.SUSPENDED -> R.string.pkg_badge_suspended
    PackageBadge.ARCHIVED -> R.string.pkg_badge_archived
    PackageBadge.DEBUG -> R.string.pkg_badge_debug
    PackageBadge.PREVIEW -> R.string.pkg_badge_preview
    PackageBadge.OBB -> R.string.pkg_badge_obb
    PackageBadge.APK -> R.string.pkg_badge_apk
    PackageBadge.APK_BASE -> R.string.pkg_badge_apk_base
    PackageBadge.SPLIT_MODULE -> R.string.pkg_badge_split_module
    PackageBadge.APKS -> R.string.pkg_badge_apks
    PackageBadge.XAPK -> R.string.pkg_badge_xapk
    PackageBadge.APKM -> R.string.pkg_badge_apkm
    PackageBadge.AAB -> R.string.pkg_badge_aab
    PackageBadge.INSTALLED -> R.string.pkg_badge_installed
    PackageBadge.UPDATE -> R.string.pkg_badge_update
    PackageBadge.OLDER -> R.string.pkg_badge_older
    PackageBadge.SIGNATURE_MISMATCH -> R.string.pkg_badge_signature_mismatch
    PackageBadge.INCOMPLETE -> R.string.pkg_badge_incomplete
    PackageBadge.INCOMPATIBLE -> R.string.pkg_badge_incompatible
    PackageBadge.CORRUPT -> R.string.pkg_badge_corrupt
}

fun packageFormatLabelRes(format: PackageFormat): Int = when (format) {
    PackageFormat.APK -> R.string.pkg_badge_apk
    PackageFormat.APK_BASE -> R.string.pkg_badge_apk_base
    PackageFormat.SPLIT_MODULE -> R.string.pkg_badge_split_module
    PackageFormat.APKS -> R.string.pkg_badge_apks
    PackageFormat.XAPK -> R.string.pkg_badge_xapk
    PackageFormat.APKM_ZIP -> R.string.pkg_badge_apkm
    PackageFormat.AAB -> R.string.pkg_badge_aab
    PackageFormat.UNKNOWN -> R.string.pkg_format_unknown
    PackageFormat.INVALID -> R.string.pkg_badge_corrupt
}

fun packageRelationLabelRes(relation: PackageInstallRelation): Int = when (relation) {
    PackageInstallRelation.NOT_INSTALLED -> R.string.pkg_rel_not_installed
    PackageInstallRelation.INSTALLED_SAME -> R.string.pkg_badge_installed
    PackageInstallRelation.UPDATE -> R.string.pkg_badge_update
    PackageInstallRelation.DOWNGRADE -> R.string.pkg_badge_older
    PackageInstallRelation.SIGNATURE_MISMATCH -> R.string.pkg_badge_signature_mismatch
    PackageInstallRelation.UNKNOWN -> R.string.pkg_format_unknown
}

@Composable
fun PackageBadgeChip(
    badge: PackageBadge,
    modifier: Modifier = Modifier
) {
    val ext = LocalTodFilesColors.current
    val (accent, textColor) = when (badge.tone) {
        PackageBadgeTone.DANGER -> TodFilesColors.DangerRed to TodFilesColors.DangerRed
        PackageBadgeTone.WARNING -> TodFilesColors.WarningAmber to if (ext.isAmoledDark) TodFilesColors.WarningAmber else Color(0xFFB45309)
        PackageBadgeTone.POSITIVE -> TodFilesColors.SuccessGreen to if (ext.isAmoledDark) Color(0xFF4ADE80) else TodFilesColors.SuccessGreen
        PackageBadgeTone.INFO -> TodFilesColors.ElectricBlue to if (ext.isAmoledDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
        PackageBadgeTone.NEUTRAL -> ext.mutedText to ext.mutedText
    }
    val shape = RoundedCornerShape(6.dp)
    Text(
        text = stringResource(packageBadgeLabelRes(badge)),
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 12.sp
        ),
        color = textColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(shape)
            .background(accent.copy(alpha = if (ext.isAmoledDark) 0.16f else 0.10f))
            .border(0.75.dp, accent.copy(alpha = if (ext.isAmoledDark) 0.42f else 0.28f), shape)
            .padding(horizontal = 5.dp, vertical = 1.5.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PackageBadgeRow(
    badges: List<PackageBadge>,
    modifier: Modifier = Modifier,
    maxVisible: Int = 2
) {
    val shown = remember(badges, maxVisible) {
        if (maxVisible > 0) PackageBadgeResolver.prioritizeForRow(badges, maxVisible)
        else badges.distinct().sortedByDescending { it.priority }
    }
    if (shown.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        shown.forEach { badge ->
            PackageBadgeChip(badge)
        }
    }
}

@Composable
fun PackageInspectorDialog(
    summary: PackageInspectionSummary,
    installState: InstallSessionState,
    canRequestInstalls: Boolean,
    useBinaryUnits: Boolean,
    onDismiss: () -> Unit,
    onInstallLegacyApk: (String) -> Unit,
    onInstallSplitContainer: (PackageInspectionSummary) -> Unit,
    onCancelInstall: () -> Unit,
    onRequestInstallPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalTodFilesColors.current
    var iconBitmap by remember(summary.sourcePath, summary.packageName) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(summary.sourcePath, summary.packageName) {
        val isInstalledDataPath = summary.sourcePath.startsWith("/data/") &&
            summary.comparison.relation == PackageInstallRelation.INSTALLED_SAME
        iconBitmap = if (isInstalledDataPath && !summary.packageName.isNullOrBlank()) {
            MediaThumbnailLoader.loadAppIcon(context, summary.packageName, 256)
        } else {
            MediaThumbnailLoader.loadPackageFileIcon(summary.sourcePath, context, 256)
                ?: summary.packageName?.takeIf { it.isNotBlank() }?.let {
                    MediaThumbnailLoader.loadAppIcon(context, it, 256)
                }
        }
    }

    val isInstalledView = summary.sourcePath.startsWith("/data/") &&
        summary.comparison.relation == PackageInstallRelation.INSTALLED_SAME &&
        !summary.canInstallDirectly && !summary.canInstallViaSplitSession

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = TodFilesRadius.OneUiCard,
        modifier = modifier.testTag("package_inspector_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (iconBitmap != null && !iconBitmap!!.isRecycled) {
                    Image(
                        bitmap = iconBitmap!!.asImageBitmap(),
                        contentDescription = summary.appLabel ?: summary.displayName,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    HyperOsSquircleBadge(
                        icon = Icons.Filled.Android,
                        color = TodFilesColors.ApkGreen,
                        contentDescription = null,
                        size = 44.dp,
                        solidFill = true
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.appLabel?.takeIf { it.isNotBlank() } ?: summary.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!summary.packageName.isNullOrBlank()) {
                        Text(
                            text = summary.packageName,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                            color = ext.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (summary.badges.isNotEmpty()) {
                    PackageBadgeRow(badges = summary.badges, maxVisible = 0)
                }

                InspectorField(
                    label = stringResource(R.string.pkg_format),
                    value = stringResource(packageFormatLabelRes(summary.format))
                )

                val versionText = buildString {
                    append(summary.versionName?.takeIf { it.isNotBlank() } ?: "—")
                    summary.versionCode?.let { append(" ($it)") }
                }
                InspectorField(
                    label = stringResource(R.string.pkg_version),
                    value = versionText,
                    mono = true
                )

                if (summary.minSdk != null || summary.targetSdk != null) {
                    InspectorField(
                        label = stringResource(R.string.pkg_sdk),
                        value = "minSdk ${summary.minSdk ?: "—"} · targetSdk ${summary.targetSdk ?: "—"}",
                        mono = true
                    )
                }

                if (summary.abis.isNotEmpty()) {
                    InspectorField(
                        label = stringResource(R.string.pkg_abis),
                        value = summary.abis.joinToString(", "),
                        mono = true
                    )
                }

                InspectorField(
                    label = stringResource(R.string.pkg_code_size),
                    value = FileTypeClassifier.formatBytes(summary.fileSizeBytes, useBinaryUnits),
                    mono = true
                )

                summary.installedStorage?.takeIf { it.isDetailedAvailable }?.let { st ->
                    InspectorField(
                        label = stringResource(R.string.pkg_data_cache_size),
                        value = stringResource(
                            R.string.pkg_data_cache_value,
                            FileTypeClassifier.formatBytes(st.dataBytes, useBinaryUnits),
                            FileTypeClassifier.formatBytes(st.cacheBytes, useBinaryUnits)
                        ),
                        mono = true
                    )
                }

                if (!isInstalledView) {
                    val relLabel = stringResource(packageRelationLabelRes(summary.comparison.relation))
                    val relExtra = summary.installedVersionName?.let { iv ->
                        " · ${stringResource(R.string.pkg_installed_ver, iv, summary.installedVersionCode ?: 0L)}"
                    }.orEmpty()
                    InspectorField(
                        label = stringResource(R.string.pkg_relation),
                        value = relLabel + relExtra
                    )
                    if (summary.comparison.usedCertificateRotation) {
                        Text(
                            text = stringResource(R.string.pkg_cert_rotation_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = TodFilesColors.ElectricBlue
                        )
                    }
                }

                if (summary.signerSha256s.isNotEmpty()) {
                    InspectorField(
                        label = stringResource(R.string.pkg_signer_sha256),
                        value = summary.signerSha256s.joinToString("\n") { it.take(32) + "…" },
                        mono = true
                    )
                }

                if (summary.splits.isNotEmpty()) {
                    HorizontalDivider(thickness = 1.dp, color = ext.border)
                    Text(
                        text = stringResource(R.string.pkg_splits_count, summary.splits.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.mutedText
                    )
                    summary.splits.take(12).forEach { sp ->
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = sp.fileName,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = FileTypeClassifier.formatBytes(sp.sizeBytes, useBinaryUnits),
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.mutedText
                            )
                        }
                    }
                }

                if (summary.obbEntries.isNotEmpty()) {
                    InspectorField(
                        label = stringResource(R.string.pkg_badge_obb),
                        value = summary.obbEntries.joinToString("\n"),
                        mono = true
                    )
                }

                summary.compatibilityNote?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (summary.isCompatibleWithDevice) ext.mutedText else TodFilesColors.WarningAmber
                    )
                }

                summary.errorDetail?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = TodFilesColors.DangerRed
                    )
                }

                summary.informationalJsonNote?.let { note ->
                    Text(
                        text = stringResource(R.string.pkg_json_info_only, note),
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.mutedText
                    )
                }

                // Live PackageInstaller session status
                when (installState) {
                    is InstallSessionState.Preparing -> {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.pkg_install_preparing),
                            style = MaterialTheme.typography.labelMedium,
                            color = TodFilesColors.ElectricBlue
                        )
                        LinearProgressIndicator(
                            progress = { installState.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    is InstallSessionState.WaitingUserConfirmation -> {
                        Text(
                            text = stringResource(R.string.pkg_install_waiting_confirm),
                            style = MaterialTheme.typography.labelMedium,
                            color = TodFilesColors.ElectricBlue
                        )
                    }
                    is InstallSessionState.Succeeded -> {
                        Text(
                            text = stringResource(R.string.pkg_install_succeeded),
                            style = MaterialTheme.typography.labelMedium,
                            color = TodFilesColors.SuccessGreen
                        )
                    }
                    is InstallSessionState.Failed -> {
                        Text(
                            text = installState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = TodFilesColors.DangerRed
                        )
                    }
                    is InstallSessionState.Cancelled -> {
                        Text(
                            text = stringResource(R.string.pkg_install_cancelled),
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.mutedText
                        )
                    }
                    InstallSessionState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when {
                installState is InstallSessionState.Preparing -> {
                    OutlinedButton(onClick = onCancelInstall) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
                !isInstalledView && !canRequestInstalls &&
                    (summary.canInstallDirectly || summary.canInstallViaSplitSession) -> {
                    Button(onClick = onRequestInstallPermission) {
                        Text(stringResource(R.string.pkg_allow_unknown_sources))
                    }
                }
                summary.canInstallViaSplitSession -> {
                    val splitLabelRes = when (summary.comparison.relation) {
                        PackageInstallRelation.UPDATE -> R.string.pkg_action_update_apk
                        PackageInstallRelation.INSTALLED_SAME -> R.string.pkg_action_reinstall_apk
                        else -> R.string.pkg_install_split
                    }
                    Button(onClick = { onInstallSplitContainer(summary) }) {
                        Text(stringResource(splitLabelRes))
                    }
                }
                summary.canInstallDirectly -> {
                    val apkLabelRes = when (summary.comparison.relation) {
                        PackageInstallRelation.UPDATE -> R.string.pkg_action_update_apk
                        PackageInstallRelation.INSTALLED_SAME -> R.string.pkg_action_reinstall_apk
                        else -> R.string.pkg_install_apk
                    }
                    Button(onClick = { onInstallLegacyApk(summary.sourcePath) }) {
                        Text(stringResource(apkLabelRes))
                    }
                }
                else -> {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        },
        dismissButton = {
            if (summary.canInstallDirectly || summary.canInstallViaSplitSession ||
                installState is InstallSessionState.Preparing
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close))
                }
            }
        }
    )
}

@Composable
private fun InspectorField(label: String, value: String, mono: Boolean = false) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LocalTodFilesColors.current.mutedText
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (mono) JetBrainsMono else MaterialTheme.typography.bodySmall.fontFamily
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
