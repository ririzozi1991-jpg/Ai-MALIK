package com.example.ui.owner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.autosystem.*
import com.example.data.ai.MalikAiEngine
import com.example.data.model.AutoSystemLogRecord
import com.example.data.model.PlatformConfig
import com.example.data.model.UserProfile
import com.example.data.repository.FirestoreRepository
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun AutoSystemDashboardSection(
    userId: String,
    profile: UserProfile?,
    config: PlatformConfig,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    isOwner: Boolean
) {
    val scope = rememberCoroutineScope()
    val healthReport by AutoSystemMonitor.latestHealthReport.collectAsState()
    val subsystems by AutoSystemMonitor.subsystemsFlow.collectAsState()
    val errors by AutoSystemMonitor.errorsFlow.collectAsState()
    val autoRepairEnabled by AutoSystemMonitor.autoRepairEnabled.collectAsState()
    val repairHistory by MalikSelfRepair.repairHistory.collectAsState()
    val pendingApprovals by MalikSelfRepair.pendingApprovals.collectAsState()
    val snapshots by MalikSelfRepair.snapshotsList.collectAsState()
    val auditMessages by MalikSelfRepair.auditMessages.collectAsState()
    val evolutionLog by SelfEvolutionAdvisor.evolutionLog.collectAsState()
    val updatePackage by MalikAutoUpdate.latestPackageInfo.collectAsState()
    val currentAppVersion by MalikAutoUpdate.currentActiveVersion.collectAsState()
    val persistedLogs by repository.observeAutoSystemLogs(userId).collectAsState(initial = emptyList())
    val conversations by repository.observeConversations(userId).collectAsState(initial = emptyList())
    val projects by repository.observeProjects(userId).collectAsState(initial = emptyList())

    var isBusy by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val statusColor = when (healthReport.overallStatus) {
        OverallHealthStatus.HEALTHY -> MalikEmerald
        OverallHealthStatus.RECOVERING -> MalikCyan
        OverallHealthStatus.DEGRADED -> MalikAmber
        OverallHealthStatus.CRITICAL -> MalikRed
    }

    fun buildRuntimeContext(): RuntimeStateContext = RuntimeStateContext(
        platformConfig = config,
        conversationsCount = conversations.size,
        projectsCount = projects.size,
        ownerCredits = profile?.credits ?: 0L,
        onRestoreConfig = { restored ->
            scope.launch { repository.updatePlatformConfig(restored) }
        },
        onSwitchAiProvider = { provider -> AutoSystemMonitor.setActiveAiProvider(provider) },
        onClearCaches = { System.gc() }
    )

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Central AUTO SYSTEM Status & Kill Switch Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MalikSurfaceVariant),
            shape = RoundedCornerShape(16.dp),
            border = CardDefaults.outlinedCardBorder().copy(
                brush = Brush.horizontalGradient(listOf(statusColor, MalikViolet))
            ),
            modifier = Modifier.fillMaxWidth().testTag("auto_system_card")
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(statusColor.copy(alpha = 0.16f))
                                .border(1.dp, statusColor, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.HealthAndSafety, contentDescription = "صحة النظام", tint = statusColor, modifier = Modifier.size(22.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("MALIK AUTO SYSTEM", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black), color = MalikTextPrimary)
                            Text("المراقبة والإصلاح والتحديث الذاتي", style = MaterialTheme.typography.labelSmall, color = statusColor)
                        }
                    }

                    Surface(
                        color = statusColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "${healthReport.healthScore}% • ${healthReport.overallStatus.labelAr}",
                            color = statusColor,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(healthReport.summaryAr, style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)

                Spacer(modifier = Modifier.height(12.dp))

                // 4 Live Metrics Tiles
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AutoMetricTile("مكتشفة", "${healthReport.detectedCount}", MalikAmber, Modifier.weight(1f))
                    AutoMetricTile("تم إصلاحها", "${healthReport.fixedCount}", MalikEmerald, Modifier.weight(1f))
                    AutoMetricTile("بانتظار المالك", "${pendingApprovals.size}", MalikCyan, Modifier.weight(1f))
                    AutoMetricTile("تراجع/حظر", "${healthReport.rolledBackCount + healthReport.blockedSafetyCount}", MalikRed, Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Telemetry Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "الاستجابة: ${healthReport.avgLatencyMs}ms • الذاكرة: ${healthReport.memoryUsagePercent}% (${healthReport.usedMemoryMb}/${healthReport.maxMemoryMb}MB)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MalikTextTertiary
                    )
                    Text(
                        text = "${healthReport.activeSubsystemsHealthy}/${healthReport.totalSubsystems} سليم",
                        style = MaterialTheme.typography.labelSmall,
                        color = MalikEmerald
                    )
                }
                Text(
                    text = "مزود الذكاء النشط: ${healthReport.activeAiProvider}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MalikCyan,
                    modifier = Modifier.padding(top = 4.dp)
                )

                HorizontalDivider(color = MalikBorder, modifier = Modifier.padding(vertical = 12.dp))

                // Auto-Repair Toggle & Kill Switch (Owner Protected)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تفعيل الإصلاح الذاتي التلقائي", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                        Text(
                            text = if (autoRepairEnabled) "يعمل تلقائياً للإصلاحات الآمنة منخفضة المخاطر" else "متوقف بواسطة المالك (Kill Switch)",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (autoRepairEnabled) MalikEmerald else MalikRed
                        )
                    }
                    Switch(
                        checked = autoRepairEnabled,
                        enabled = isOwner,
                        onCheckedChange = { enabled ->
                            AutoSystemMonitor.setAutoRepairEnabled(enabled)
                            scope.launch {
                                repository.updatePlatformConfig(config.copy(autoRepairEnabled = enabled))
                            }
                            statusBanner = if (enabled) "تم تفعيل دورة الإصلاح الذاتي." else "تم إيقاف الإصلاح التلقائي."
                        },
                        modifier = Modifier.testTag("auto_repair_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Primary Actions Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            isBusy = true
                            scope.launch {
                                try {
                                    val rep = MalikAutoCoordinator.runFullDiagnosticAndRepairCycle(
                                        userId = userId,
                                        repository = repository,
                                        aiEngine = aiEngine,
                                        config = config,
                                        conversationsCount = conversations.size,
                                        projectsCount = projects.size,
                                        ownerCredits = profile?.credits ?: 0L
                                    )
                                    statusBanner = "✓ اكتمل الفحص (${rep.healthScore}%): ${rep.summaryAr}"
                                } catch (e: Exception) {
                                    statusBanner = "تعذر إكمال الفحص: ${e.message}"
                                } finally {
                                    isBusy = false
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("run_diagnostics_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.BuildCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("فحص وإصلاح", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }

                    Button(
                        onClick = {
                            MalikSelfRepair.emergencyKillSwitch()
                            scope.launch {
                                repository.updatePlatformConfig(config.copy(autoRepairEnabled = false))
                            }
                            statusBanner = "⛔ تم تفعيل زر الإيقاف الفوري (Kill Switch)!"
                        },
                        enabled = isOwner && autoRepairEnabled,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("kill_switch_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = MalikRed, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إيقاف فوري", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            isBusy = true
                            scope.launch {
                                val res = MalikAutoCoordinator.checkAndStageUpdate(
                                    userId = userId,
                                    repository = repository,
                                    config = config,
                                    conversationsCount = conversations.size,
                                    projectsCount = projects.size,
                                    ownerCredits = profile?.credits ?: 0L
                                )
                                statusBanner = res.noteAr
                                isBusy = false
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("check_updates_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp), tint = MalikCyan)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("فحص التحديثات", color = MalikCyan, style = MaterialTheme.typography.labelMedium)
                    }

                    OutlinedButton(
                        onClick = {
                            isBusy = true
                            scope.launch {
                                val insights = MalikAutoCoordinator.runEvolutionCycle(userId, repository, aiEngine)
                                statusBanner = "✓ تم توليد ${insights.size} توصيات تطوير ذاتي جديدة."
                                isBusy = false
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("run_evolution_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = MalikAmber)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("التطوير الذاتي", color = MalikAmber, style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (statusBanner != null) {
                    Text(
                        text = statusBanner ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MalikCyan,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }

                Text(
                    text = "ملاحظة تقنية: تنفّذ المعالجات التشغيلية (تبديل المزودين، تعافي الجلسات، تنظيف المهام، التراجع للنسخ الاحتياطية) لحظياً داخل التطبيق، بينما تُرفع تعديلات الكود المصدري أو الصلاحيات الحرجة لموافقة المالك وبناء CI/CD.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MalikTextTertiary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        // 2. Pending Owner Approvals Queue (Critical Operations)
        if (pendingApprovals.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MalikSurface),
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikAmber, MalikRed)))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("تدخلات بانتظار موافقة المالك (${pendingApprovals.size})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MalikAmber)
                    pendingApprovals.forEach { approval ->
                        Surface(
                            color = MalikSurfaceVariant,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(approval.titleAr, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                                Text(approval.detailsAr, style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary, modifier = Modifier.padding(top = 4.dp))
                                Text(approval.suggestedPatchOrAction, style = MaterialTheme.typography.labelSmall, color = MalikCyan, modifier = Modifier.padding(top = 4.dp))
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            MalikSelfRepair.approvePendingAction(approval.id, buildRuntimeContext())
                                            statusBanner = "✓ تم اعتماد الإجراء: ${approval.titleAr}"
                                        },
                                        enabled = isOwner,
                                        colors = ButtonDefaults.buttonColors(containerColor = MalikEmerald, contentColor = Color(0xFF002114)),
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) {
                                        Text("موافقة وتنفيذ")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            MalikSelfRepair.rejectPendingAction(approval.id)
                                            statusBanner = "تم رفض الإجراء: ${approval.titleAr}"
                                        },
                                        enabled = isOwner,
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) {
                                        Text("رفض", color = MalikRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Version & Auto-Update Status Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MalikSurface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("تفاصيل الإصدار والتحديث الذاتي (MALIK AUTO UPDATE)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MalikCyan)
                Text("الإصدار المثبت حالياً: $currentAppVersion  |  الإصدار الأحدث: ${config.latestVersion}", style = MaterialTheme.typography.bodySmall, color = MalikTextPrimary)
                Text("حالة التحقق: ${updatePackage?.statusAr ?: "جاهز للفحص الدوري"}", style = MaterialTheme.typography.labelSmall, color = MalikEmerald)
                if (config.updateFeatures.isNotBlank()) {
                    Text("• الميزات الجديدة: ${config.updateFeatures}", style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                }
                if (config.updateFixes.isNotBlank()) {
                    Text("• الإصلاحات: ${config.updateFixes}", style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                }
                if (config.updatePerfImprovements.isNotBlank()) {
                    Text("• تحسينات الأداء: ${config.updatePerfImprovements}", style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                }
                if (snapshots.isNotEmpty()) {
                    HorizontalDivider(color = MalikBorder, modifier = Modifier.padding(vertical = 6.dp))
                    val latestSnap = snapshots.first()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("آخر نسخة احتياطية: ${latestSnap.snapshotId}", style = MaterialTheme.typography.labelSmall, color = MalikTextTertiary)
                        TextButton(
                            onClick = {
                                MalikSelfRepair.restoreSnapshot(latestSnap.snapshotId, buildRuntimeContext())
                                statusBanner = "تمت استعادة النسخة ${latestSnap.snapshotId}"
                            },
                            enabled = isOwner,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("استعادة النسخة", color = MalikAmber)
                        }
                    }
                }
            }
        }

        // 4. Subsystem Monitoring Matrix
        Card(
            colors = CardDefaults.cardColors(containerColor = MalikSurface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("حالة المكونات والخدمات المراقبة", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                subsystems.take(10).forEach { sub ->
                    val subColor = if (sub.healthy) MalikEmerald else if (sub.degraded) MalikAmber else MalikRed
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(sub.subsystem.displayNameAr, style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                        Text(
                            text = "${if (sub.healthy) "سليم" else "تنبيه"} (${sub.avgLatencyMs}ms)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = subColor
                        )
                    }
                }
            }
        }

        // 5. Recent Repair, Evolution & Audit Log
        Card(
            colors = CardDefaults.cardColors(containerColor = MalikSurface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("سجل الإصلاحات والأمان والتطوير الذاتي", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)

                if (auditMessages.isEmpty() && repairHistory.isEmpty() && evolutionLog.isEmpty() && persistedLogs.isEmpty() && errors.isEmpty()) {
                    Text("لا توجد أعطال أو تدخلات مسجلة حتى الآن — النظام مستقر.", style = MaterialTheme.typography.bodySmall, color = MalikTextTertiary)
                }

                auditMessages.take(5).forEach { msg ->
                    Text("• $msg", style = MaterialTheme.typography.bodySmall, color = MalikCyan)
                }

                evolutionLog.take(3).forEach { evo ->
                    Surface(color = MalikSurfaceVariant, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("تطوير ذاتي (${evo.area}): ${evo.title}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MalikAmber)
                            Text(evo.recommendationAr, style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                        }
                    }
                }

                persistedLogs.take(5).forEach { log: AutoSystemLogRecord ->
                    Surface(color = MalikSurfaceVariant, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("${log.title} [${log.status}]", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                            Text(log.summary.take(220), style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoMetricTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        color = MalikSurface,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black), color = accent)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MalikTextSecondary)
        }
    }
}
