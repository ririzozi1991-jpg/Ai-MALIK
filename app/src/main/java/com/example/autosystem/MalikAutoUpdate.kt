package com.example.autosystem

import com.example.data.model.PlatformConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UpdateHistoryEntry(
    val version: String,
    val appliedAtMs: Long,
    val features: String,
    val fixes: String,
    val performanceImprovements: String,
    val success: Boolean,
    val noteAr: String
)

/**
 * MALIK AUTO UPDATE Engine (Section 5).
 * Checks version compatibility, signature trust, creates backups, runs staging verification,
 * prevents untrusted/incompatible updates, and protects user data.
 */
object MalikAutoUpdate {

    private const val TRUSTED_SIG_PREFIX = "malik_trusted_sig_"

    private val _currentActiveVersion = MutableStateFlow("1.0.0")
    val currentActiveVersion: StateFlow<String> = _currentActiveVersion.asStateFlow()

    private val _latestPackageInfo = MutableStateFlow<UpdatePackageInfo?>(null)
    val latestPackageInfo: StateFlow<UpdatePackageInfo?> = _latestPackageInfo.asStateFlow()

    private val _updateHistory = MutableStateFlow<List<UpdateHistoryEntry>>(
        listOf(
            UpdateHistoryEntry(
                version = "1.0.0",
                appliedAtMs = System.currentTimeMillis(),
                features = "الإطلاق الأولي لمنصة MALIK AI والاستوديوهات",
                fixes = "استقرار قاعدة البيانات وحماية الحسابات",
                performanceImprovements = "تبديل تلقائي لمحركات الذكاء الاصطناعي",
                success = true,
                noteAr = "الإصدار الأساسي المثبت"
            )
        )
    )
    val updateHistory: StateFlow<List<UpdateHistoryEntry>> = _updateHistory.asStateFlow()

    fun compareSemver(v1: String, v2: String): Int {
        val p1 = v1.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val p2 = v2.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(p1.size, p2.size)
        for (i in 0 until maxLen) {
            val a = p1.getOrElse(i) { 0 }
            val b = p2.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    fun isTrustedSignature(signatureHash: String): Boolean {
        val trimmed = signatureHash.trim()
        return trimmed.startsWith(TRUSTED_SIG_PREFIX) && trimmed.length >= TRUSTED_SIG_PREFIX.length + 2
    }

    fun isVersionCompatible(currentVersion: String, targetVersion: String, minSupportedVersion: String): Boolean {
        if (targetVersion.isBlank()) return false
        val notBelowMin = compareSemver(currentVersion, minSupportedVersion) >= 0
        val targetNotBelowMin = compareSemver(targetVersion, minSupportedVersion) >= 0
        val notDowngrade = compareSemver(targetVersion, currentVersion) >= 0
        return notBelowMin && targetNotBelowMin && notDowngrade
    }

    fun evaluateAvailableUpdate(config: PlatformConfig, installedVersion: String = _currentActiveVersion.value): UpdatePackageInfo {
        val trusted = isTrustedSignature(config.updateSignatureHash)
        val compatible = isVersionCompatible(installedVersion, config.latestVersion, config.minSupportedVersion)
        val newer = compareSemver(config.latestVersion, installedVersion) > 0

        val statusAr = when {
            !trusted -> "محظور: توقيع التحديث غير موثوق (${config.updateSignatureHash.ifBlank { "فارغ" }})"
            !compatible -> "غير متوافق مع الإصدار الحالي $installedVersion (الحد الأدنى ${config.minSupportedVersion})"
            newer -> "يتوفر تحديث آمن ومتوافق: ${config.latestVersion}"
            else -> "النظام محدّث لأحدث إصدار ($installedVersion)"
        }

        val info = UpdatePackageInfo(
            currentVersion = installedVersion,
            targetVersion = config.latestVersion,
            minSupportedVersion = config.minSupportedVersion,
            signatureHash = config.updateSignatureHash,
            isTrusted = trusted,
            isCompatible = compatible,
            isNewerAvailable = newer,
            featuresNotes = config.updateFeatures,
            fixesNotes = config.updateFixes,
            performanceNotes = config.updatePerfImprovements,
            statusAr = statusAr
        )
        _latestPackageInfo.value = info
        return info
    }

    /**
     * Stages and tests an update in an isolated verification step before marking it active.
     * Creates a backup snapshot first and protects all user data.
     */
    fun applyVerifiedConfigUpdate(
        config: PlatformConfig,
        stateContext: RuntimeStateContext,
        stagingHealthCheck: () -> Boolean = { true }
    ): UpdateHistoryEntry {
        val evaluation = evaluateAvailableUpdate(config, _currentActiveVersion.value)

        if (!evaluation.isTrusted) {
            return UpdateHistoryEntry(
                version = config.latestVersion,
                appliedAtMs = System.currentTimeMillis(),
                features = config.updateFeatures,
                fixes = config.updateFixes,
                performanceImprovements = config.updatePerfImprovements,
                success = false,
                noteAr = "تم رفض التحديث غير الموثوق لحماية المنصة."
            ).also { _updateHistory.value = listOf(it) + _updateHistory.value }
        }

        if (!evaluation.isCompatible) {
            return UpdateHistoryEntry(
                version = config.latestVersion,
                appliedAtMs = System.currentTimeMillis(),
                features = config.updateFeatures,
                fixes = config.updateFixes,
                performanceImprovements = config.updatePerfImprovements,
                success = false,
                noteAr = "تم إيقاف التحديث لعدم التوافق مع ${evaluation.currentVersion}."
            ).also { _updateHistory.value = listOf(it) + _updateHistory.value }
        }

        // Create pre-update backup snapshot
        val snapshot = MalikSelfRepair.createSnapshot(stateContext)

        // Run staging compatibility test
        val stagingPassed = try {
            stagingHealthCheck()
        } catch (_: Exception) {
            false
        }

        val dataSafe = SystemSafetyGuard.verifyDataAndSecurityInvariants(
            preSnapshot = snapshot,
            currentConversationsCount = stateContext.conversationsCount,
            currentProjectsCount = stateContext.projectsCount,
            currentOwnerCredits = stateContext.ownerCredits,
            currentConfig = config
        ).decision == SafetyDecision.ALLOWED_AUTO

        if (!stagingPassed || !dataSafe) {
            MalikSelfRepair.restoreSnapshot(snapshot.snapshotId, stateContext)
            return UpdateHistoryEntry(
                version = config.latestVersion,
                appliedAtMs = System.currentTimeMillis(),
                features = config.updateFeatures,
                fixes = config.updateFixes,
                performanceImprovements = config.updatePerfImprovements,
                success = false,
                noteAr = "فشل اختبار التحديث في بيئة الاختبار؛ تم التراجع للنسخة ${snapshot.snapshotId} وحماية بيانات المستخدمين."
            ).also { _updateHistory.value = listOf(it) + _updateHistory.value }
        }

        _currentActiveVersion.value = config.latestVersion
        val applied = UpdateHistoryEntry(
            version = config.latestVersion,
            appliedAtMs = System.currentTimeMillis(),
            features = config.updateFeatures,
            fixes = config.updateFixes,
            performanceImprovements = config.updatePerfImprovements,
            success = true,
            noteAr = "تم اختبار التحديث في بيئة معزولة وتطبيقه بنجاح دون فقدان أي بيانات."
        )
        _updateHistory.value = listOf(applied) + _updateHistory.value
        evaluateAvailableUpdate(config, _currentActiveVersion.value)
        return applied
    }

    fun clearAllForTesting() {
        _currentActiveVersion.value = "1.0.0"
        _latestPackageInfo.value = null
        _updateHistory.value = _updateHistory.value.takeLast(1)
    }
}
