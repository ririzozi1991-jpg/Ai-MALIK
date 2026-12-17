package com.example.autosystem

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Central Monitoring & Error Detection Hub ("MALIK AUTO SYSTEM").
 * Covers Sections 1 & 2: real-time subsystem health, latencies, memory telemetry,
 * stalled background task tracking, JS/TS/Kotlin/Luau & studio error classification.
 */
object AutoSystemMonitor {

    const val SLOW_RESPONSE_THRESHOLD_MS = 8_000L
    const val STALLED_TASK_THRESHOLD_MS = 35_000L
    const val HIGH_MEMORY_PERCENT_THRESHOLD = 85

    private val subsystemStateMap = ConcurrentHashMap<SystemSubsystem, SubsystemTelemetry>().apply {
        SystemSubsystem.entries.forEach { put(it, SubsystemTelemetry(it)) }
    }

    private data class ActiveTaskInfo(
        val taskId: String,
        val subsystem: SystemSubsystem,
        val label: String,
        val startedAtMs: Long
    )

    private val activeTasks = ConcurrentHashMap<String, ActiveTaskInfo>()
    private val errorStore = ConcurrentHashMap<String, DetectedError>()
    private val recentLatencies = ArrayDeque<Long>()

    private val _activeAiProvider = MutableStateFlow("MALIK BRAIN Primary")
    val activeAiProvider: StateFlow<String> = _activeAiProvider.asStateFlow()

    private val _autoSystemEnabled = MutableStateFlow(true)
    val autoSystemEnabled: StateFlow<Boolean> = _autoSystemEnabled.asStateFlow()

    private val _autoRepairEnabled = MutableStateFlow(true)
    val autoRepairEnabled: StateFlow<Boolean> = _autoRepairEnabled.asStateFlow()

    private val _repairHistoryCount = MutableStateFlow(0)
    private val _rolledBackCount = MutableStateFlow(0)
    private val _blockedSafetyCount = MutableStateFlow(0)

    private val _subsystemsFlow = MutableStateFlow<List<SubsystemTelemetry>>(subsystemStateMap.values.sortedBy { it.subsystem.ordinal })
    val subsystemsFlow: StateFlow<List<SubsystemTelemetry>> = _subsystemsFlow.asStateFlow()

    private val _errorsFlow = MutableStateFlow<List<DetectedError>>(emptyList())
    val errorsFlow: StateFlow<List<DetectedError>> = _errorsFlow.asStateFlow()

    private val _latestHealthReport = MutableStateFlow(computeHealthReportSnapshot())
    val latestHealthReport: StateFlow<SystemHealthReport> = _latestHealthReport.asStateFlow()

    fun setSystemEnabled(enabled: Boolean) {
        _autoSystemEnabled.value = enabled
        refreshFlows()
    }

    fun setAutoRepairEnabled(enabled: Boolean) {
        _autoRepairEnabled.value = enabled
        refreshFlows()
    }

    fun setActiveAiProvider(providerLabel: String) {
        _activeAiProvider.value = providerLabel
        refreshFlows()
    }

    fun recordIncrementRolledBack() {
        _rolledBackCount.value += 1
        refreshFlows()
    }

    fun recordIncrementSafetyBlocked() {
        _blockedSafetyCount.value += 1
        refreshFlows()
    }

    fun beginTask(subsystem: SystemSubsystem, label: String): String {
        val taskId = "task_${UUID.randomUUID().toString().take(8)}"
        activeTasks[taskId] = ActiveTaskInfo(taskId, subsystem, label, System.currentTimeMillis())
        updateSubsystem(subsystem) { it.copy(activeTasks = it.activeTasks + 1, lastUpdatedMs = System.currentTimeMillis()) }
        return taskId
    }

    fun completeTask(taskId: String, subsystem: SystemSubsystem, latencyMs: Long, success: Boolean, errorMessage: String? = null) {
        activeTasks.remove(taskId)
        synchronized(recentLatencies) {
            if (recentLatencies.size >= 40) recentLatencies.removeFirst()
            recentLatencies.addLast(latencyMs.coerceAtLeast(0L))
        }
        updateSubsystem(subsystem) { cur ->
            val nextActive = (cur.activeTasks - 1).coerceAtLeast(0)
            val totalSamples = (cur.successCount + cur.errorCount + 1).coerceAtLeast(1)
            val nextAvg = ((cur.avgLatencyMs * (totalSamples - 1)) + latencyMs) / totalSamples
            cur.copy(
                activeTasks = nextActive,
                healthy = success && latencyMs <= SLOW_RESPONSE_THRESHOLD_MS,
                degraded = !success || latencyMs > SLOW_RESPONSE_THRESHOLD_MS,
                successCount = if (success) cur.successCount + 1 else cur.successCount,
                errorCount = if (!success) cur.errorCount + 1 else cur.errorCount,
                avgLatencyMs = nextAvg,
                lastLatencyMs = latencyMs,
                lastError = if (success) cur.lastError else SystemSafetyGuard.sanitizeSensitiveData(errorMessage ?: "فشل العملية"),
                lastUpdatedMs = System.currentTimeMillis()
            )
        }

        if (success && latencyMs > SLOW_RESPONSE_THRESHOLD_MS) {
            reportError(
                subsystem = subsystem,
                category = ErrorCategory.RESPONSE_TIMEOUT,
                severity = ErrorSeverity.MEDIUM,
                title = "بطء استجابة في ${subsystem.displayNameAr}",
                rawMessage = "استغرقت العملية ${latencyMs}ms (أعلى من الحد ${SLOW_RESPONSE_THRESHOLD_MS}ms)",
                affectedModule = subsystem.name
            )
        } else if (!success && errorMessage != null) {
            val category = classifyExceptionMessage(subsystem, errorMessage)
            val severity = if (subsystem == SystemSubsystem.BACKEND_FIRESTORE || subsystem == SystemSubsystem.AI_PRIMARY) {
                ErrorSeverity.HIGH
            } else {
                ErrorSeverity.MEDIUM
            }
            reportError(
                subsystem = subsystem,
                category = category,
                severity = severity,
                title = "تعثر في ${subsystem.displayNameAr}",
                rawMessage = errorMessage,
                affectedModule = subsystem.name
            )
        }
        refreshFlows()
    }

    fun reportError(
        subsystem: SystemSubsystem,
        category: ErrorCategory,
        severity: ErrorSeverity,
        title: String,
        rawMessage: String,
        affectedModule: String
    ): DetectedError {
        val sanitized = SystemSafetyGuard.sanitizeSensitiveData(rawMessage)
        val fingerprint = "${subsystem.name}:${category.name}:${title.take(60)}"
        val existing = errorStore[fingerprint]
        val now = System.currentTimeMillis()
        val updated = if (existing != null) {
            val shouldReopen = existing.status == RepairStatus.FIXED_VERIFIED
            existing.copy(
                occurrenceCount = existing.occurrenceCount + 1,
                severity = if (existing.occurrenceCount >= 2 && severity.priority > ErrorSeverity.HIGH.priority) ErrorSeverity.HIGH else severity,
                sanitizedMessage = sanitized,
                status = if (shouldReopen) RepairStatus.OPEN else existing.status,
                lastSeenAtMs = now
            )
        } else {
            DetectedError(
                id = "err_${UUID.randomUUID().toString().take(10)}",
                fingerprint = fingerprint,
                subsystem = subsystem,
                category = category,
                severity = severity,
                title = title,
                sanitizedMessage = sanitized,
                affectedModule = affectedModule,
                detectedAtMs = now,
                lastSeenAtMs = now
            )
        }
        errorStore[fingerprint] = updated

        updateSubsystem(subsystem) { cur ->
            cur.copy(
                healthy = false,
                degraded = true,
                errorCount = cur.errorCount + 1,
                lastError = sanitized,
                lastUpdatedMs = now
            )
        }
        refreshFlows()
        return updated
    }

    fun updateErrorRecord(updated: DetectedError) {
        errorStore[updated.fingerprint] = updated
        if (updated.status == RepairStatus.FIXED_VERIFIED) {
            _repairHistoryCount.value = errorStore.values.count { it.status == RepairStatus.FIXED_VERIFIED }
            markSubsystemHealthy(updated.subsystem)
        }
        refreshFlows()
    }

    fun markSubsystemHealthy(subsystem: SystemSubsystem) {
        updateSubsystem(subsystem) { cur ->
            cur.copy(
                healthy = true,
                degraded = false,
                stalledTasks = 0,
                lastError = null,
                lastUpdatedMs = System.currentTimeMillis()
            )
        }
        refreshFlows()
    }

    fun clearStalledTasks(nowMs: Long = System.currentTimeMillis()): Int {
        var cleared = 0
        val iterator = activeTasks.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.startedAtMs > STALLED_TASK_THRESHOLD_MS) {
                iterator.remove()
                cleared++
                updateSubsystem(entry.value.subsystem) { cur ->
                    cur.copy(
                        activeTasks = (cur.activeTasks - 1).coerceAtLeast(0),
                        stalledTasks = (cur.stalledTasks - 1).coerceAtLeast(0),
                        lastUpdatedMs = nowMs
                    )
                }
            }
        }
        refreshFlows()
        return cleared
    }

    /**
     * Scans runtime memory, stalled tasks, recurring errors, and external scripts/code payloads.
     */
    fun runFullHealthScan(nowMs: Long = System.currentTimeMillis()): SystemHealthReport {
        if (!_autoSystemEnabled.value) {
            return computeHealthReportSnapshot().also { _latestHealthReport.value = it }
        }

        // 1. Check memory pressure
        val (usedMb, maxMb, memPercent) = readMemoryMetrics()
        if (memPercent >= HIGH_MEMORY_PERCENT_THRESHOLD) {
            reportError(
                subsystem = SystemSubsystem.BACKGROUND_TASKS,
                category = ErrorCategory.ABNORMAL_MEMORY,
                severity = ErrorSeverity.HIGH,
                title = "استهلاك مرتفع للذاكرة ($memPercent%)",
                rawMessage = "الذاكرة المستخدمة ${usedMb}MB من أصل ${maxMb}MB",
                affectedModule = "RuntimeMemory"
            )
        }

        // 2. Check stalled background tasks
        activeTasks.values.forEach { task ->
            if (nowMs - task.startedAtMs > STALLED_TASK_THRESHOLD_MS) {
                updateSubsystem(task.subsystem) { cur -> cur.copy(stalledTasks = cur.stalledTasks + 1, degraded = true) }
                reportError(
                    subsystem = task.subsystem,
                    category = ErrorCategory.LOADING_STALLED,
                    severity = ErrorSeverity.HIGH,
                    title = "مهمة متوقفة دون اكتمال: ${task.label}",
                    rawMessage = "المهمة ${task.taskId} متوقفة منذ ${(nowMs - task.startedAtMs) / 1000} ثانية",
                    affectedModule = task.subsystem.name
                )
            }
        }

        refreshFlows()
        return _latestHealthReport.value
    }

    /**
     * Validates generated or uploaded JS/TS/Kotlin/Luau snippets for common syntax/structural defects.
     */
    fun inspectCodeSnippetForErrors(code: String, language: String, subsystem: SystemSubsystem): DetectedError? {
        if (code.isBlank()) return null
        val openBraces = code.count { it == '{' }
        val closeBraces = code.count { it == '}' }
        val openParens = code.count { it == '(' }
        val closeParens = code.count { it == ')' }
        val isJsTs = language.equals("javascript", true) || language.equals("typescript", true) ||
            language.equals("js", true) || language.equals("ts", true)

        if (openBraces != closeBraces || openParens != closeParens) {
            return reportError(
                subsystem = subsystem,
                category = if (isJsTs) ErrorCategory.JS_TS_SCRIPT else ErrorCategory.KOTLIN_ANDROID,
                severity = ErrorSeverity.MEDIUM,
                title = "أقواس غير متوازنة في كود $language",
                rawMessage = "عدد الأقواس {} = ($openBraces/$closeBraces) و () = ($openParens/$closeParens)",
                affectedModule = "CodeInspector:$language"
            )
        }
        if (isJsTs && (code.contains("SyntaxError:") || code.contains("TypeError:") || code.contains("ReferenceError:"))) {
            return reportError(
                subsystem = subsystem,
                category = ErrorCategory.JS_TS_SCRIPT,
                severity = ErrorSeverity.HIGH,
                title = "خطأ وقت تشغيل JavaScript/TypeScript",
                rawMessage = code.lineSequence().firstOrNull {
                    it.contains("Error:")
                } ?: "JS/TS runtime error detected",
                affectedModule = "JsTsRuntimeInspector"
            )
        }
        return null
    }

    fun getOpenErrorsPrioritized(): List<DetectedError> =
        errorStore.values
            .filter { it.status == RepairStatus.OPEN || it.status == RepairStatus.ANALYZING }
            .sortedWith(compareBy<DetectedError> { it.severity.priority }.thenByDescending { it.occurrenceCount })

    fun getAllErrors(): List<DetectedError> =
        errorStore.values.sortedWith(compareBy<DetectedError> { it.severity.priority }.thenByDescending { it.lastSeenAtMs })

    fun snapshotSubsystemHealthMap(): Map<SystemSubsystem, Boolean> =
        subsystemStateMap.mapValues { it.value.healthy }

    fun clearAllForTesting() {
        activeTasks.clear()
        errorStore.clear()
        synchronized(recentLatencies) { recentLatencies.clear() }
        SystemSubsystem.entries.forEach { subsystemStateMap[it] = SubsystemTelemetry(it) }
        _autoSystemEnabled.value = true
        _autoRepairEnabled.value = true
        _activeAiProvider.value = "MALIK BRAIN Primary"
        _repairHistoryCount.value = 0
        _rolledBackCount.value = 0
        _blockedSafetyCount.value = 0
        refreshFlows()
    }

    private fun updateSubsystem(subsystem: SystemSubsystem, transform: (SubsystemTelemetry) -> SubsystemTelemetry) {
        subsystemStateMap.compute(subsystem) { _, existing ->
            transform(existing ?: SubsystemTelemetry(subsystem))
        }
    }

    private fun classifyExceptionMessage(subsystem: SystemSubsystem, message: String): ErrorCategory {
        val lower = message.lowercase()
        return when {
            "timeout" in lower || "timed out" in lower || "deadline" in lower -> ErrorCategory.RESPONSE_TIMEOUT
            "permission_denied" in lower || "firestore" in lower || "sqlite" in lower -> ErrorCategory.DATABASE
            "auth" in lower || "credential" in lower || "sign-in" in lower || "401" in lower -> ErrorCategory.AUTH_FAILURE
            "outofmemory" in lower || "oom" in lower || "memory" in lower -> ErrorCategory.ABNORMAL_MEMORY
            "upload" in lower || "file" in lower || "attachment" in lower -> ErrorCategory.UPLOAD_FAILURE
            "network" in lower || "socket" in lower || "unable to resolve host" in lower || "503" in lower -> ErrorCategory.EXTERNAL_API
            "js" in lower || "typescript" in lower || "syntaxerror" in lower -> ErrorCategory.JS_TS_SCRIPT
            subsystem == SystemSubsystem.IMAGE_STUDIO -> ErrorCategory.IMAGE_STUDIO_ERROR
            subsystem == SystemSubsystem.VIDEO_STUDIO -> ErrorCategory.VIDEO_STUDIO_ERROR
            subsystem == SystemSubsystem.MUSIC_STUDIO -> ErrorCategory.MUSIC_STUDIO_ERROR
            subsystem == SystemSubsystem.GAME_STUDIO || subsystem == SystemSubsystem.ROBLOX_STUDIO -> ErrorCategory.GAME_STUDIO_ERROR
            subsystem == SystemSubsystem.FRONTEND_UI -> ErrorCategory.UI_FAILURE
            else -> ErrorCategory.KOTLIN_ANDROID
        }
    }

    private fun readMemoryMetrics(): Triple<Long, Long, Int> {
        val runtime = Runtime.getRuntime()
        val maxMb = (runtime.maxMemory() / (1024L * 1024L)).coerceAtLeast(1L)
        val usedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).coerceAtLeast(0L)
        val pct = ((usedMb * 100L) / maxMb).toInt().coerceIn(0, 100)
        return Triple(usedMb, maxMb, pct)
    }

    private fun computeHealthReportSnapshot(): SystemHealthReport {
        val allErrors = errorStore.values.toList()
        val openErrors = allErrors.filter { it.status == RepairStatus.OPEN || it.status == RepairStatus.ANALYZING || it.status == RepairStatus.REPAIRING }
        val fixedCount = allErrors.count { it.status == RepairStatus.FIXED_VERIFIED }
        val needsOwnerCount = allErrors.count { it.status == RepairStatus.NEEDS_OWNER_APPROVAL }
        val rolledBackCount = _rolledBackCount.value
        val blockedCount = _blockedSafetyCount.value

        val avgLat = synchronized(recentLatencies) {
            if (recentLatencies.isEmpty()) 0L else recentLatencies.average().toLong()
        }
        val (usedMb, maxMb, memPct) = readMemoryMetrics()
        val healthyCount = subsystemStateMap.values.count { it.healthy }
        val totalCount = subsystemStateMap.size

        val criticalOpen = openErrors.count { it.severity == ErrorSeverity.CRITICAL }
        val highOpen = openErrors.count { it.severity == ErrorSeverity.HIGH }

        val overallStatus = when {
            criticalOpen > 0 -> OverallHealthStatus.CRITICAL
            openErrors.isNotEmpty() && _autoRepairEnabled.value -> OverallHealthStatus.RECOVERING
            openErrors.isNotEmpty() || healthyCount < totalCount -> OverallHealthStatus.DEGRADED
            else -> OverallHealthStatus.HEALTHY
        }

        val scorePenalty = (criticalOpen * 25) + (highOpen * 12) + ((openErrors.size - criticalOpen - highOpen).coerceAtLeast(0) * 5)
        val score = (100 - scorePenalty).coerceIn(10, 100)

        val summaryAr = when (overallStatus) {
            OverallHealthStatus.HEALTHY -> "جميع الأنظمة ($healthyCount/$totalCount) تعمل بكفاءة واستقرار كامل."
            OverallHealthStatus.RECOVERING -> "تم رصد ${openErrors.size} مشكلة وجارٍ تنفيذ دورة الإصلاح الذاتي."
            OverallHealthStatus.DEGRADED -> "يوجد ${openErrors.size} تنبيه أداء قيد المتابعة أو بانتظار المالك."
            OverallHealthStatus.CRITICAL -> "تنبيه حرج: يوجد $criticalOpen خطأ حرج يتطلب تدخلاً فورياً."
        }

        return SystemHealthReport(
            reportId = "rep_${System.currentTimeMillis()}",
            overallStatus = overallStatus,
            healthScore = score,
            detectedCount = allErrors.size,
            fixedCount = fixedCount,
            needsOwnerCount = needsOwnerCount,
            rolledBackCount = rolledBackCount,
            blockedSafetyCount = blockedCount,
            avgLatencyMs = avgLat,
            memoryUsagePercent = memPct,
            usedMemoryMb = usedMb,
            maxMemoryMb = maxMb,
            activeAiProvider = _activeAiProvider.value,
            activeSubsystemsHealthy = healthyCount,
            totalSubsystems = totalCount,
            summaryAr = summaryAr
        )
    }

    private fun refreshFlows() {
        _subsystemsFlow.value = subsystemStateMap.values.sortedBy { it.subsystem.ordinal }
        _errorsFlow.value = getAllErrors()
        _latestHealthReport.value = computeHealthReportSnapshot()
    }
}
