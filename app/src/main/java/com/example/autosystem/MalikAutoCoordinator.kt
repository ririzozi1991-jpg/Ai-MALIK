package com.example.autosystem

import com.example.data.ai.MalikAiEngine
import com.example.data.model.AutoSystemLogRecord
import com.example.data.model.HealthReportRecord
import com.example.data.model.PlatformConfig
import com.example.data.repository.FirestoreRepository
import kotlinx.coroutines.flow.firstOrNull

/**
 * Coordinates MALIK AUTO SYSTEM across Monitor, SelfRepair, AutoUpdate, Evolution, and Firestore audit persistence.
 */
object MalikAutoCoordinator {

    suspend fun runFullDiagnosticAndRepairCycle(
        userId: String,
        repository: FirestoreRepository,
        aiEngine: MalikAiEngine,
        config: PlatformConfig,
        conversationsCount: Int,
        projectsCount: Int,
        ownerCredits: Long,
        onRestoreConfig: (PlatformConfig) -> Unit = {}
    ): SystemHealthReport {
        AutoSystemMonitor.setSystemEnabled(config.autoSystemEnabled)
        AutoSystemMonitor.setAutoRepairEnabled(config.autoRepairEnabled)

        // 1. Run health scan across memory, stalled jobs, and subsystems
        val preReport = AutoSystemMonitor.runFullHealthScan()

        // 2. Evaluate updates if enabled
        if (config.autoUpdateEnabled) {
            MalikAutoUpdate.evaluateAvailableUpdate(config)
        }

        // 3. Run autonomous repair cycle
        val context = RuntimeStateContext(
            platformConfig = config,
            conversationsCount = conversationsCount,
            projectsCount = projectsCount,
            ownerCredits = ownerCredits,
            onRestoreConfig = onRestoreConfig,
            onSwitchAiProvider = { provider -> AutoSystemMonitor.setActiveAiProvider(provider) },
            onClearCaches = { System.gc() }
        )

        MalikSelfRepair.runRepairCycle(
            stateContext = context,
            aiDiagnosticRefiner = { error ->
                aiEngine.diagnoseSystemError(error)
            },
            onPersistAudit = { error, attempt ->
                val logType = when (error.status) {
                    RepairStatus.FIXED_VERIFIED -> "REPAIR_APPLIED"
                    RepairStatus.FAILED_ROLLED_BACK -> "REPAIR_ROLLED_BACK"
                    RepairStatus.NEEDS_OWNER_APPROVAL -> "APPROVAL_REQUESTED"
                    RepairStatus.BLOCKED_BY_SAFETY -> "SAFETY_BLOCK"
                    else -> "ERROR_DETECTED"
                }
                val record = AutoSystemLogRecord(
                    id = error.id,
                    userId = userId,
                    logType = logType,
                    subsystem = error.subsystem.name,
                    severity = error.severity.name,
                    status = when (error.status) {
                        RepairStatus.FIXED_VERIFIED -> "FIXED_VERIFIED"
                        RepairStatus.FAILED_ROLLED_BACK -> "FAILED_ROLLED_BACK"
                        RepairStatus.NEEDS_OWNER_APPROVAL -> "NEEDS_OWNER_APPROVAL"
                        RepairStatus.BLOCKED_BY_SAFETY -> "BLOCKED_BY_SAFETY"
                        else -> "OPEN"
                    },
                    title = error.title.take(180),
                    summary = SystemSafetyGuard.sanitizeSensitiveData(
                        buildString {
                            appendLine(error.sanitizedMessage)
                            if (error.rootCauseAnalysis.isNotBlank()) appendLine(error.rootCauseAnalysis)
                            if (error.proposedFixSummary.isNotBlank()) appendLine(error.proposedFixSummary)
                            if (attempt != null) appendLine(attempt.summaryAr)
                        }
                    ),
                    affectedModule = error.affectedModule,
                    snapshotId = attempt?.snapshotId.orEmpty()
                )
                repository.saveAutoSystemLog(userId, record)
            }
        )

        // 4. Generate and persist final health report
        val finalReport = AutoSystemMonitor.runFullHealthScan()
        val persistedReport = HealthReportRecord(
            userId = userId,
            overallStatus = when (finalReport.overallStatus) {
                OverallHealthStatus.HEALTHY -> "HEALTHY"
                OverallHealthStatus.DEGRADED -> "DEGRADED"
                OverallHealthStatus.CRITICAL -> "CRITICAL"
                OverallHealthStatus.RECOVERING -> "RECOVERING"
            },
            healthScore = finalReport.healthScore.toLong(),
            detectedCount = finalReport.detectedCount.toLong(),
            fixedCount = finalReport.fixedCount.toLong(),
            needsOwnerCount = finalReport.needsOwnerCount.toLong(),
            avgLatencyMs = finalReport.avgLatencyMs,
            memoryUsagePercent = finalReport.memoryUsagePercent.toLong(),
            summary = finalReport.summaryAr
        )
        repository.saveHealthReport(userId, persistedReport)
        return finalReport.also {
            if (it.detectedCount == 0 && preReport.detectedCount == 0) {
                // Ensure report flows are updated cleanly
            }
        }
    }

    suspend fun runEvolutionCycle(
        userId: String,
        repository: FirestoreRepository,
        aiEngine: MalikAiEngine
    ): List<EvolutionDecision> {
        val subsystems = AutoSystemMonitor.subsystemsFlow.value
        val health = AutoSystemMonitor.latestHealthReport.value
        val decisions = SelfEvolutionAdvisor.runEvolutionAnalysis(
            subsystems = subsystems,
            healthReport = health,
            aiEvolutionGenerator = { brief -> aiEngine.generateEvolutionInsights(brief) }
        )
        decisions.firstOrNull()?.let { top ->
            repository.saveAutoSystemLog(
                userId,
                AutoSystemLogRecord(
                    userId = userId,
                    logType = "EVOLUTION_DECISION",
                    subsystem = "FRONTEND_UI",
                    severity = "LOW",
                    status = "INFO",
                    title = top.title,
                    summary = "${top.recommendationAr}\n${top.codeQualityNote}",
                    affectedModule = top.area
                )
            )
        }
        return decisions
    }

    suspend fun checkAndStageUpdate(
        userId: String,
        repository: FirestoreRepository,
        config: PlatformConfig,
        conversationsCount: Int,
        projectsCount: Int,
        ownerCredits: Long
    ): UpdateHistoryEntry {
        val context = RuntimeStateContext(
            platformConfig = config,
            conversationsCount = conversationsCount,
            projectsCount = projectsCount,
            ownerCredits = ownerCredits
        )
        val entry = MalikAutoUpdate.applyVerifiedConfigUpdate(config, context)
        repository.saveAutoSystemLog(
            userId,
            AutoSystemLogRecord(
                userId = userId,
                logType = if (entry.success) "UPDATE_APPLIED" else "UPDATE_BLOCKED",
                subsystem = "BACKGROUND_TASKS",
                severity = if (entry.success) "LOW" else "HIGH",
                status = if (entry.success) "FIXED_VERIFIED" else "BLOCKED_BY_SAFETY",
                title = "تحديث النظام ${entry.version}",
                summary = "${entry.noteAr}\nالميزات: ${entry.features}\nالإصلاحات: ${entry.fixes}",
                affectedModule = "MalikAutoUpdate"
            )
        )
        return entry
    }
}
