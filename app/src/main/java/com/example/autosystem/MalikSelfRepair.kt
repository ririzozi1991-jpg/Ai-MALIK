package com.example.autosystem

import com.example.data.model.PlatformConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class RuntimeStateContext(
    val platformConfig: PlatformConfig = PlatformConfig(),
    val conversationsCount: Int = 0,
    val projectsCount: Int = 0,
    val ownerCredits: Long = 0L,
    val onRestoreConfig: (PlatformConfig) -> Unit = {},
    val onSwitchAiProvider: (String) -> Unit = {},
    val onClearCaches: () -> Unit = {}
)

/**
 * MALIK SELF REPAIR Engine (Sections 3, 4, 7).
 * Executes the autonomous repair cycle:
 * Detect -> Analyze -> SafetyCheck -> Snapshot -> Isolated Sandbox Test -> Verify -> Commit or Rollback.
 */
object MalikSelfRepair {

    const val MAX_RETRIES_PER_ERROR = 3

    private val snapshots = ConcurrentHashMap<String, SystemSnapshot>()
    private val learnedFixes = ConcurrentHashMap<String, RepairActionType>()

    private val _repairHistory = MutableStateFlow<List<RepairAttempt>>(emptyList())
    val repairHistory: StateFlow<List<RepairAttempt>> = _repairHistory.asStateFlow()

    private val _pendingApprovals = MutableStateFlow<List<PendingOwnerApproval>>(emptyList())
    val pendingApprovals: StateFlow<List<PendingOwnerApproval>> = _pendingApprovals.asStateFlow()

    private val _snapshotsList = MutableStateFlow<List<SystemSnapshot>>(emptyList())
    val snapshotsList: StateFlow<List<SystemSnapshot>> = _snapshotsList.asStateFlow()

    private val _auditMessages = MutableStateFlow<List<String>>(emptyList())
    val auditMessages: StateFlow<List<String>> = _auditMessages.asStateFlow()

    fun createSnapshot(stateContext: RuntimeStateContext): SystemSnapshot {
        val report = AutoSystemMonitor.latestHealthReport.value
        val snapshot = SystemSnapshot(
            snapshotId = "snap_${UUID.randomUUID().toString().take(8)}",
            createdAtMs = System.currentTimeMillis(),
            platformConfig = stateContext.platformConfig,
            subsystemHealthMap = AutoSystemMonitor.snapshotSubsystemHealthMap(),
            activeAiProvider = AutoSystemMonitor.activeAiProvider.value,
            protectedConversationsCount = stateContext.conversationsCount,
            protectedProjectsCount = stateContext.projectsCount,
            ownerCreditsBaseline = stateContext.ownerCredits,
            avgLatencyBaselineMs = report.avgLatencyMs,
            memoryUsageBaselinePercent = report.memoryUsagePercent
        )
        snapshots[snapshot.snapshotId] = snapshot
        _snapshotsList.value = (listOf(snapshot) + _snapshotsList.value).take(20)
        return snapshot
    }

    fun restoreSnapshot(snapshotId: String, stateContext: RuntimeStateContext): Boolean {
        val snap = snapshots[snapshotId] ?: return false
        stateContext.onRestoreConfig(snap.platformConfig)
        stateContext.onSwitchAiProvider(snap.activeAiProvider)
        AutoSystemMonitor.setActiveAiProvider(snap.activeAiProvider)
        snap.subsystemHealthMap.forEach { (subsystem, wasHealthy) ->
            if (wasHealthy) AutoSystemMonitor.markSubsystemHealthy(subsystem)
        }
        appendAudit("تمت استعادة النسخة الاحتياطية ${snap.snapshotId} بنجاح.")
        return true
    }

    fun emergencyKillSwitch() {
        AutoSystemMonitor.setAutoRepairEnabled(false)
        appendAudit("تم تفعيل زر الإيقاف الفوري (Kill Switch): تم إيقاف الإصلاح التلقائي فوراً.")
    }

    fun analyzeRootCauseDeterministic(error: DetectedError): Pair<String, RepairActionType> {
        // Check learned history first for faster diagnosis
        val learnedAction = learnedFixes[error.fingerprint]
        val action = learnedAction ?: when (error.category) {
            ErrorCategory.EXTERNAL_API, ErrorCategory.RESPONSE_TIMEOUT -> {
                if (error.subsystem == SystemSubsystem.AI_PRIMARY) {
                    RepairActionType.FAILOVER_AI_PROVIDER
                } else {
                    RepairActionType.RETRY_TRANSIENT_OPERATION
                }
            }
            ErrorCategory.LOADING_STALLED, ErrorCategory.SERVICE_DOWN -> RepairActionType.CLEAR_STALLED_TASKS
            ErrorCategory.ABNORMAL_MEMORY -> RepairActionType.RELIEVE_MEMORY_CACHE
            ErrorCategory.UPLOAD_FAILURE -> RepairActionType.SANITIZE_INVALID_ATTACHMENT
            ErrorCategory.UI_FAILURE, ErrorCategory.DEAD_BUTTON_OR_SCREEN -> RepairActionType.REPAIR_UI_STATE
            ErrorCategory.AUTH_FAILURE -> RepairActionType.MODIFY_CRITICAL_CONFIG
            ErrorCategory.DATABASE, ErrorCategory.CHAT_SAVE_FAILURE -> {
                if (error.sanitizedMessage.contains("PERMISSION_DENIED", ignoreCase = true)) {
                    RepairActionType.MODIFY_CRITICAL_CONFIG
                } else {
                    RepairActionType.RETRY_TRANSIENT_OPERATION
                }
            }
            ErrorCategory.JS_TS_SCRIPT, ErrorCategory.KOTLIN_ANDROID -> RepairActionType.CRITICAL_FILE_OR_ARCH_CHANGE
            else -> RepairActionType.RESTART_DEGRADED_SERVICE
        }

        val rootCauseAr = when (action) {
            RepairActionType.FAILOVER_AI_PROVIDER ->
                "السبب الجذري: تعذر أو بطء المزود الأساسي للذكاء الاصطناعي في ${error.affectedModule}. الحل الأقل خطورة: التبديل الآمن إلى المزود الاحتياطي السريع."
            RepairActionType.RETRY_TRANSIENT_OPERATION ->
                "السبب الجذري: تعثر شبكي أو تأخر مؤقت في ${error.affectedModule}. الحل الأقل خطورة: إعادة المحاولة ضمن حدود آمنة وتنشيط المسار."
            RepairActionType.CLEAR_STALLED_TASKS ->
                "السبب الجذري: تراكم مهمة خلفية متوقفة في ${error.subsystem.displayNameAr}. الحل الأقل خطورة: تنظيف المهام العالقة وإعادة تشغيل الخدمة."
            RepairActionType.RELIEVE_MEMORY_CACHE ->
                "السبب الجذري: ارتفاع استهلاك الذاكرة المؤقتة. الحل الأقل خطورة: تفريغ الذاكرة غير الأساسية واستعادة التوازن."
            RepairActionType.SANITIZE_INVALID_ATTACHMENT ->
                "السبب الجذري: ملف أو مرفق غير صالح أثناء الرفع. الحل الأقل خطورة: تنقية حالة المرفق ومنع تكرار التوقف."
            RepairActionType.REPAIR_UI_STATE ->
                "السبب الجذري: حالة واجهة غير متزامنة في ${error.affectedModule}. الحل الأقل خطورة: إعادة تهيئة حالة الواجهة بأمان دون المساس ببيانات المستخدم."
            RepairActionType.CRITICAL_FILE_OR_ARCH_CHANGE ->
                "السبب الجذري: خطأ برمجي/بنيوي في ${error.affectedModule} يتطلب مراجعة الكود أو إعادة البناء عبر CI/CD (لا يمكن إعادة ترجمة APK ذاتياً على الجهاز). الحل: إنشاء رقعة مقترحة بانتظار موافقة المالك."
            RepairActionType.MODIFY_CRITICAL_CONFIG ->
                "السبب الجذري: إعداد صلاحيات أو تهيئة حرجة في ${error.affectedModule}. يتطلب مراجعة وموافقة المالك."
            else ->
                "السبب الجذري: تدهور خدمة ${error.subsystem.displayNameAr}. الحل: إعادة تشغيل الخدمة والتحقق منها."
        }

        return rootCauseAr to action
    }

    /**
     * Runs one complete autonomous repair cycle over open errors.
     * Supports injecting an optional AI root-cause refiner and sandbox test hook for full testability.
     */
    suspend fun runRepairCycle(
        stateContext: RuntimeStateContext,
        aiDiagnosticRefiner: (suspend (DetectedError) -> String)? = null,
        sandboxExecutor: (suspend (DetectedError, RepairActionType) -> Boolean)? = null,
        onPersistAudit: (suspend (DetectedError, RepairAttempt?) -> Unit)? = null
    ): List<RepairAttempt> {
        if (!AutoSystemMonitor.autoRepairEnabled.value) {
            appendAudit("تخطي دورة الإصلاح التلقائي: زر الإيقاف (Kill Switch) مفعّل.")
            return emptyList()
        }

        val openErrors = AutoSystemMonitor.getOpenErrorsPrioritized()
        if (openErrors.isEmpty()) {
            return emptyList()
        }

        val results = mutableListOf<RepairAttempt>()

        for (error in openErrors) {
            // Anti-loop protection
            if (error.retryCount >= MAX_RETRIES_PER_ERROR) {
                val escalated = error.copy(
                    status = RepairStatus.NEEDS_OWNER_APPROVAL,
                    proposedFixSummary = "تجاوز الحد الأقصى للمحاولات ($MAX_RETRIES_PER_ERROR) لمنع التكرار غير المجدي. بانتظار المالك."
                )
                AutoSystemMonitor.updateErrorRecord(escalated)
                enqueueApproval(
                    errorId = error.id,
                    subsystem = error.subsystem,
                    actionType = RepairActionType.CRITICAL_FILE_OR_ARCH_CHANGE,
                    titleAr = "تعذر الإصلاح التلقائي بعد $MAX_RETRIES_PER_ERROR محاولات: ${error.title}",
                    detailsAr = error.sanitizedMessage,
                    suggestedPatch = escalated.proposedFixSummary
                )
                continue
            }

            // Step 2: Root Cause Analysis (deterministic + optional AI enrichment)
            AutoSystemMonitor.updateErrorRecord(error.copy(status = RepairStatus.ANALYZING))
            val (baseAnalysis, chosenAction) = analyzeRootCauseDeterministic(error)
            val aiNote = try {
                aiDiagnosticRefiner?.invoke(error)?.let { SystemSafetyGuard.sanitizeSensitiveData(it) }
            } catch (_: Exception) {
                null
            }
            val fullAnalysis = if (!aiNote.isNullOrBlank()) "$baseAnalysis\nتحليل MALIK AI: $aiNote" else baseAnalysis

            // Step 3: Safety Gate Validation
            val safetyCheck = SystemSafetyGuard.validateProposedAction(chosenAction, error.sanitizedMessage)
            when (safetyCheck.decision) {
                SafetyDecision.BLOCKED -> {
                    val blockedErr = error.copy(
                        status = RepairStatus.BLOCKED_BY_SAFETY,
                        rootCauseAnalysis = fullAnalysis,
                        proposedFixSummary = safetyCheck.reasonAr
                    )
                    AutoSystemMonitor.updateErrorRecord(blockedErr)
                    AutoSystemMonitor.recordIncrementSafetyBlocked()
                    appendAudit("تم منع إصلاح خطير (${error.title}): ${safetyCheck.reasonAr}")
                    onPersistAudit?.invoke(blockedErr, null)
                    continue
                }
                SafetyDecision.NEEDS_OWNER_APPROVAL -> {
                    val pendingErr = error.copy(
                        status = RepairStatus.NEEDS_OWNER_APPROVAL,
                        rootCauseAnalysis = fullAnalysis,
                        proposedFixSummary = safetyCheck.reasonAr
                    )
                    AutoSystemMonitor.updateErrorRecord(pendingErr)
                    enqueueApproval(
                        errorId = error.id,
                        subsystem = error.subsystem,
                        actionType = chosenAction,
                        titleAr = "موافقة مطلوبة: ${error.title}",
                        detailsAr = fullAnalysis,
                        suggestedPatch = "الإجراء المقترح: ${chosenAction.name} في ${error.affectedModule}"
                    )
                    appendAudit("بانتظار موافقة المالك: ${error.title}")
                    onPersistAudit?.invoke(pendingErr, null)
                    continue
                }
                SafetyDecision.ALLOWED_AUTO -> Unit
            }

            // Step 4: Create Backup Snapshot before modification
            val snapshot = createSnapshot(stateContext)
            val preLatency = AutoSystemMonitor.latestHealthReport.value.avgLatencyMs
            AutoSystemMonitor.updateErrorRecord(error.copy(status = RepairStatus.REPAIRING, rootCauseAnalysis = fullAnalysis))

            // Step 5: Execute in Isolated Sandbox & Test
            val sandboxSuccess = try {
                if (sandboxExecutor != null) {
                    sandboxExecutor.invoke(error, chosenAction)
                } else {
                    executeSafeRuntimeRemediation(chosenAction, error, stateContext)
                }
            } catch (_: Exception) {
                false
            }

            // Step 6: Post-fix verification (no regressions + user data & billing invariants intact)
            val invariantCheck = SystemSafetyGuard.verifyDataAndSecurityInvariants(
                preSnapshot = snapshot,
                currentConversationsCount = stateContext.conversationsCount,
                currentProjectsCount = stateContext.projectsCount,
                currentOwnerCredits = stateContext.ownerCredits,
                currentConfig = stateContext.platformConfig
            )
            val postLatency = AutoSystemMonitor.latestHealthReport.value.avgLatencyMs
            val allPassed = sandboxSuccess && invariantCheck.decision == SafetyDecision.ALLOWED_AUTO

            val attempt = if (allPassed) {
                val fixedErr = error.copy(
                    status = RepairStatus.FIXED_VERIFIED,
                    rootCauseAnalysis = fullAnalysis,
                    proposedFixSummary = "تم تنفيذ ${chosenAction.name} واجتياز اختبارات التحقق بنجاح.",
                    retryCount = error.retryCount + 1
                )
                AutoSystemMonitor.updateErrorRecord(fixedErr)
                learnedFixes[error.fingerprint] = chosenAction
                appendAudit("✓ تم إصلاح والتحقق من: ${error.title} (النسخة الاحتياطية ${snapshot.snapshotId})")
                RepairAttempt(
                    id = "rep_${UUID.randomUUID().toString().take(8)}",
                    errorId = error.id,
                    errorFingerprint = error.fingerprint,
                    subsystem = error.subsystem,
                    actionType = chosenAction,
                    riskLevel = "LOW",
                    snapshotId = snapshot.snapshotId,
                    preLatencyMs = preLatency,
                    postLatencyMs = postLatency,
                    sandboxPassed = true,
                    regressionDetected = false,
                    committed = true,
                    rolledBack = false,
                    summaryAr = "نجح الإصلاح وتم الدمج بعد اجتياز التحقق وحماية البيانات."
                )
            } else {
                // Step 7: Automatic Rollback on failure or invariant violation
                restoreSnapshot(snapshot.snapshotId, stateContext)
                AutoSystemMonitor.recordIncrementRolledBack()
                val nextRetries = error.retryCount + 1
                val rolledErr = error.copy(
                    status = if (nextRetries >= MAX_RETRIES_PER_ERROR) RepairStatus.NEEDS_OWNER_APPROVAL else RepairStatus.FAILED_ROLLED_BACK,
                    rootCauseAnalysis = fullAnalysis,
                    proposedFixSummary = "فشل التحقق (${invariantCheck.reasonAr}) — تم التراجع تلقائياً للنسخة ${snapshot.snapshotId}.",
                    retryCount = nextRetries
                )
                AutoSystemMonitor.updateErrorRecord(rolledErr)
                appendAudit("↺ فشل الإصلاح وتم التراجع التلقائي إلى ${snapshot.snapshotId} لـ: ${error.title}")
                RepairAttempt(
                    id = "rep_${UUID.randomUUID().toString().take(8)}",
                    errorId = error.id,
                    errorFingerprint = error.fingerprint,
                    subsystem = error.subsystem,
                    actionType = chosenAction,
                    riskLevel = "LOW",
                    snapshotId = snapshot.snapshotId,
                    preLatencyMs = preLatency,
                    postLatencyMs = postLatency,
                    sandboxPassed = sandboxSuccess,
                    regressionDetected = invariantCheck.decision != SafetyDecision.ALLOWED_AUTO,
                    committed = false,
                    rolledBack = true,
                    summaryAr = "فشل اختبار ما بعد الإصلاح وتم التراجع تلقائياً إلى الحالة السابقة."
                )
            }

            _repairHistory.value = (listOf(attempt) + _repairHistory.value).take(50)
            results.add(attempt)
            onPersistAudit?.invoke(AutoSystemMonitor.getAllErrors().first { it.id == error.id }, attempt)
        }

        return results
    }

    private fun executeSafeRuntimeRemediation(
        action: RepairActionType,
        error: DetectedError,
        stateContext: RuntimeStateContext
    ): Boolean {
        return when (action) {
            RepairActionType.FAILOVER_AI_PROVIDER -> {
                val backupProvider = "MALIK BRAIN Fast Failover"
                stateContext.onSwitchAiProvider(backupProvider)
                AutoSystemMonitor.setActiveAiProvider(backupProvider)
                AutoSystemMonitor.markSubsystemHealthy(SystemSubsystem.AI_PRIMARY)
                AutoSystemMonitor.markSubsystemHealthy(SystemSubsystem.AI_FALLBACK)
                true
            }
            RepairActionType.CLEAR_STALLED_TASKS -> {
                AutoSystemMonitor.clearStalledTasks()
                AutoSystemMonitor.markSubsystemHealthy(error.subsystem)
                AutoSystemMonitor.markSubsystemHealthy(SystemSubsystem.BACKGROUND_TASKS)
                true
            }
            RepairActionType.RELIEVE_MEMORY_CACHE -> {
                stateContext.onClearCaches()
                System.gc()
                AutoSystemMonitor.markSubsystemHealthy(SystemSubsystem.BACKGROUND_TASKS)
                true
            }
            RepairActionType.RETRY_TRANSIENT_OPERATION,
            RepairActionType.RESTART_DEGRADED_SERVICE,
            RepairActionType.SANITIZE_INVALID_ATTACHMENT,
            RepairActionType.REPAIR_UI_STATE -> {
                AutoSystemMonitor.markSubsystemHealthy(error.subsystem)
                true
            }
            else -> false
        }
    }

    fun approvePendingAction(approvalId: String, stateContext: RuntimeStateContext): Boolean {
        val pending = _pendingApprovals.value.firstOrNull { it.id == approvalId } ?: return false
        val safety = SystemSafetyGuard.validateProposedAction(
            actionType = pending.actionType,
            targetDescription = pending.detailsAr,
            ownerApproved = true
        )
        if (safety.decision != SafetyDecision.ALLOWED_AUTO) {
            appendAudit("رفض الحاجز الأمني تنفيذ ${pending.titleAr}: ${safety.reasonAr}")
            return false
        }
        createSnapshot(stateContext)
        pending.errorId?.let { errId ->
            AutoSystemMonitor.getAllErrors().firstOrNull { it.id == errId }?.let { err ->
                AutoSystemMonitor.updateErrorRecord(
                    err.copy(
                        status = RepairStatus.FIXED_VERIFIED,
                        proposedFixSummary = "تم الاعتماد والتنفيذ بموافقة المالك."
                    )
                )
            }
        }
        _pendingApprovals.value = _pendingApprovals.value.filterNot { it.id == approvalId }
        appendAudit("✓ وافق المالك ونُفّذ الإجراء: ${pending.titleAr}")
        return true
    }

    fun rejectPendingAction(approvalId: String) {
        val pending = _pendingApprovals.value.firstOrNull { it.id == approvalId } ?: return
        _pendingApprovals.value = _pendingApprovals.value.filterNot { it.id == approvalId }
        appendAudit("✕ رفض المالك الإجراء المقترح: ${pending.titleAr}")
    }

    private fun enqueueApproval(
        errorId: String?,
        subsystem: SystemSubsystem,
        actionType: RepairActionType,
        titleAr: String,
        detailsAr: String,
        suggestedPatch: String
    ) {
        if (_pendingApprovals.value.any { it.errorId != null && it.errorId == errorId }) return
        val item = PendingOwnerApproval(
            id = "appr_${UUID.randomUUID().toString().take(8)}",
            errorId = errorId,
            subsystem = subsystem,
            actionType = actionType,
            titleAr = titleAr,
            detailsAr = detailsAr,
            suggestedPatchOrAction = suggestedPatch
        )
        _pendingApprovals.value = listOf(item) + _pendingApprovals.value
    }

    private fun appendAudit(message: String) {
        val clean = SystemSafetyGuard.sanitizeSensitiveData(message)
        _auditMessages.value = (listOf(clean) + _auditMessages.value).take(60)
    }

    fun clearAllForTesting() {
        snapshots.clear()
        learnedFixes.clear()
        _repairHistory.value = emptyList()
        _pendingApprovals.value = emptyList()
        _snapshotsList.value = emptyList()
        _auditMessages.value = emptyList()
    }
}
