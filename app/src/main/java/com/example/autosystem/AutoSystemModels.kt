package com.example.autosystem

enum class SystemSubsystem(val displayNameAr: String) {
    FRONTEND_UI("الواجهة الأمامية"),
    BACKEND_FIRESTORE("الخادم وقاعدة البيانات"),
    AI_PRIMARY("محرك الذكاء الأساسي"),
    AI_FALLBACK("محرك الذكاء الاحتياطي"),
    API_CONNECTIVITY("اتصال مزودي API"),
    IMAGE_STUDIO("استوديو الصور"),
    VIDEO_STUDIO("استوديو الفيديو"),
    MUSIC_STUDIO("استوديو الموسيقى"),
    GAME_STUDIO("استوديو الألعاب"),
    ROBLOX_STUDIO("استوديو Roblox"),
    DESIGN_STUDIO("استوديو التصميم"),
    CREDITS_SYSTEM("نظام العملات"),
    AUTH_ACCOUNTS("تسجيل الدخول والحسابات"),
    FILE_STORAGE("تخزين الملفات"),
    FILE_UPLOAD("رفع الملفات"),
    BACKGROUND_TASKS("المهام الخلفية")
}

enum class ErrorCategory(val displayNameAr: String) {
    KOTLIN_ANDROID("خطأ Kotlin / Android"),
    JS_TS_SCRIPT("خطأ JavaScript / TypeScript"),
    BACKEND("خطأ Backend"),
    DATABASE("خطأ قاعدة البيانات"),
    EXTERNAL_API("خطأ اتصال خارجي"),
    UI_FAILURE("خطأ واجهة المستخدم"),
    DEAD_BUTTON_OR_SCREEN("زر أو شاشة لا تستجيب"),
    LOADING_STALLED("توقف عملية التحميل"),
    AUTH_FAILURE("مشكلة تسجيل الدخول"),
    CHAT_SAVE_FAILURE("مشكلة حفظ المحادثات"),
    UPLOAD_FAILURE("مشكلة رفع الملفات"),
    IMAGE_STUDIO_ERROR("خطأ استوديو الصور"),
    VIDEO_STUDIO_ERROR("خطأ استوديو الفيديو"),
    MUSIC_STUDIO_ERROR("خطأ استوديو الموسيقى"),
    GAME_STUDIO_ERROR("خطأ استوديو الألعاب وRoblox"),
    ABNORMAL_MEMORY("استهلاك ذاكرة غير طبيعي"),
    RESPONSE_TIMEOUT("بطء أو انتهاء مهلة الاستجابة"),
    SERVICE_DOWN("توقف خدمة")
}

enum class ErrorSeverity(val priority: Int, val labelAr: String) {
    CRITICAL(1, "حرج"),
    HIGH(2, "عالي"),
    MEDIUM(3, "متوسط"),
    LOW(4, "منخفض")
}

enum class RepairStatus(val labelAr: String) {
    OPEN("مكتشف"),
    ANALYZING("قيد التحليل"),
    REPAIRING("قيد الإصلاح"),
    FIXED_VERIFIED("تم الإصلاح والتحقق"),
    FAILED_ROLLED_BACK("فشل وتم التراجع"),
    NEEDS_OWNER_APPROVAL("بانتظار موافقة المالك"),
    BLOCKED_BY_SAFETY("محظور أمنياً")
}

enum class OverallHealthStatus(val labelAr: String) {
    HEALTHY("سليم 100%"),
    RECOVERING("جاري التعافي الذاتي"),
    DEGRADED("أداء منخفض"),
    CRITICAL("حالة حرجة")
}

enum class RepairActionType {
    FAILOVER_AI_PROVIDER,
    RETRY_TRANSIENT_OPERATION,
    RESTART_DEGRADED_SERVICE,
    CLEAR_STALLED_TASKS,
    RELIEVE_MEMORY_CACHE,
    SANITIZE_INVALID_ATTACHMENT,
    REPAIR_UI_STATE,
    MODIFY_CREDITS,
    MODIFY_PRICES,
    MODIFY_CRITICAL_CONFIG,
    CRITICAL_FILE_OR_ARCH_CHANGE,
    DELETE_DATABASE,
    DELETE_ACCOUNTS,
    DELETE_CHATS,
    DELETE_PROJECTS,
    CHANGE_PASSWORD,
    MODIFY_OWNER_ROLE,
    DISABLE_SECURITY,
    RUN_UNTRUSTED_COMMAND,
    EXPOSE_SECRETS
}

enum class SafetyDecision {
    ALLOWED_AUTO,
    NEEDS_OWNER_APPROVAL,
    BLOCKED
}

data class SafetyValidationResult(
    val decision: SafetyDecision,
    val reasonAr: String
)

data class SubsystemTelemetry(
    val subsystem: SystemSubsystem,
    val healthy: Boolean = true,
    val degraded: Boolean = false,
    val activeTasks: Int = 0,
    val stalledTasks: Int = 0,
    val errorCount: Int = 0,
    val successCount: Int = 0,
    val avgLatencyMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val lastError: String? = null,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

data class DetectedError(
    val id: String,
    val fingerprint: String,
    val subsystem: SystemSubsystem,
    val category: ErrorCategory,
    val severity: ErrorSeverity,
    val title: String,
    val sanitizedMessage: String,
    val affectedModule: String,
    val occurrenceCount: Int = 1,
    val status: RepairStatus = RepairStatus.OPEN,
    val rootCauseAnalysis: String = "",
    val proposedFixSummary: String = "",
    val retryCount: Int = 0,
    val detectedAtMs: Long = System.currentTimeMillis(),
    val lastSeenAtMs: Long = System.currentTimeMillis()
)

data class SystemSnapshot(
    val snapshotId: String,
    val createdAtMs: Long,
    val platformConfig: com.example.data.model.PlatformConfig,
    val subsystemHealthMap: Map<SystemSubsystem, Boolean>,
    val activeAiProvider: String,
    val protectedConversationsCount: Int,
    val protectedProjectsCount: Int,
    val ownerCreditsBaseline: Long,
    val avgLatencyBaselineMs: Long,
    val memoryUsageBaselinePercent: Int
)

data class RepairAttempt(
    val id: String,
    val errorId: String,
    val errorFingerprint: String,
    val subsystem: SystemSubsystem,
    val actionType: RepairActionType,
    val riskLevel: String,
    val snapshotId: String,
    val preLatencyMs: Long,
    val postLatencyMs: Long,
    val sandboxPassed: Boolean,
    val regressionDetected: Boolean,
    val committed: Boolean,
    val rolledBack: Boolean,
    val summaryAr: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class SystemHealthReport(
    val reportId: String,
    val overallStatus: OverallHealthStatus,
    val healthScore: Int,
    val detectedCount: Int,
    val fixedCount: Int,
    val needsOwnerCount: Int,
    val rolledBackCount: Int,
    val blockedSafetyCount: Int,
    val avgLatencyMs: Long,
    val memoryUsagePercent: Int,
    val usedMemoryMb: Long,
    val maxMemoryMb: Long,
    val activeAiProvider: String,
    val activeSubsystemsHealthy: Int,
    val totalSubsystems: Int,
    val summaryAr: String,
    val generatedAtMs: Long = System.currentTimeMillis()
)

data class UpdatePackageInfo(
    val currentVersion: String,
    val targetVersion: String,
    val minSupportedVersion: String,
    val signatureHash: String,
    val isTrusted: Boolean,
    val isCompatible: Boolean,
    val isNewerAvailable: Boolean,
    val featuresNotes: String,
    val fixesNotes: String,
    val performanceNotes: String,
    val statusAr: String
)

data class EvolutionDecision(
    val id: String,
    val area: String,
    val title: String,
    val recommendationAr: String,
    val codeQualityNote: String,
    val expectedImpact: String,
    val verifiedNoRegression: Boolean,
    val applied: Boolean,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class PendingOwnerApproval(
    val id: String,
    val errorId: String?,
    val subsystem: SystemSubsystem,
    val actionType: RepairActionType,
    val titleAr: String,
    val detailsAr: String,
    val suggestedPatchOrAction: String,
    val createdAtMs: Long = System.currentTimeMillis()
)
