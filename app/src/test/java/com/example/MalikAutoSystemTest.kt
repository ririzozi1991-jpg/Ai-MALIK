package com.example

import com.example.autosystem.*
import com.example.data.model.PlatformConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class MalikAutoSystemTest {

    @Before
    fun resetAutoSystem() {
        AutoSystemMonitor.clearAllForTesting()
        MalikSelfRepair.clearAllForTesting()
        MalikAutoUpdate.clearAllForTesting()
        SelfEvolutionAdvisor.clearAllForTesting()
    }

    @Test
    fun `1_monitoring_and_health_report_work`() {
        val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.IMAGE_STUDIO, "RenderConcept")
        AutoSystemMonitor.completeTask(taskId, SystemSubsystem.IMAGE_STUDIO, 420L, true)

        val report = AutoSystemMonitor.runFullHealthScan()
        assertEquals(OverallHealthStatus.HEALTHY, report.overallStatus)
        assertTrue(report.healthScore in 90..100)
        assertEquals(420L, report.avgLatencyMs)
        assertEquals(SystemSubsystem.entries.size, report.totalSubsystems)
        assertTrue(report.summaryAr.isNotBlank())
    }

    @Test
    fun `2_detects_and_classifies_known_errors_including_jsts_and_timeouts`() {
        val jsErr = AutoSystemMonitor.inspectCodeSnippetForErrors(
            code = "function test() { SyntaxError: Unexpected token }",
            language = "javascript",
            subsystem = SystemSubsystem.GAME_STUDIO
        )
        assertNotNull(jsErr)
        assertEquals(ErrorCategory.JS_TS_SCRIPT, jsErr!!.category)

        val timeoutErr = AutoSystemMonitor.reportError(
            subsystem = SystemSubsystem.AI_PRIMARY,
            category = ErrorCategory.RESPONSE_TIMEOUT,
            severity = ErrorSeverity.HIGH,
            title = "بطء استجابة المحرك الأساسي",
            rawMessage = "Request timed out after 25000ms",
            affectedModule = "MalikAiEngine"
        )
        assertEquals(ErrorSeverity.HIGH, timeoutErr.severity)

        val prioritized = AutoSystemMonitor.getOpenErrorsPrioritized()
        assertTrue(prioritized.first().severity.priority <= prioritized.last().severity.priority)
    }

    @Test
    fun `3_and_4_root_cause_analysis_and_successful_repair_verification`() = runBlocking {
        var activeProvider = "MALIK BRAIN Primary"
        val err = AutoSystemMonitor.reportError(
            subsystem = SystemSubsystem.AI_PRIMARY,
            category = ErrorCategory.RESPONSE_TIMEOUT,
            severity = ErrorSeverity.HIGH,
            title = "توقف مؤقت للمزود الأساسي",
            rawMessage = "Timeout 25000ms on primary",
            affectedModule = "MalikAiEngine"
        )

        val (rootCause, action) = MalikSelfRepair.analyzeRootCauseDeterministic(err)
        assertTrue(rootCause.contains("المزود الأساسي"))
        assertEquals(RepairActionType.FAILOVER_AI_PROVIDER, action)

        val ctx = RuntimeStateContext(
            platformConfig = PlatformConfig(),
            conversationsCount = 3,
            projectsCount = 2,
            ownerCredits = 1000L,
            onSwitchAiProvider = { activeProvider = it }
        )

        val attempts = MalikSelfRepair.runRepairCycle(
            stateContext = ctx,
            aiDiagnosticRefiner = { "تحليل إضافي: التبديل للمزود السريع يحل التأخير فوراً." }
        )

        assertEquals(1, attempts.size)
        assertTrue(attempts.first().committed)
        assertFalse(attempts.first().rolledBack)
        assertEquals("MALIK BRAIN Fast Failover", activeProvider)

        val updatedErr = AutoSystemMonitor.getAllErrors().first { it.id == err.id }
        assertEquals(RepairStatus.FIXED_VERIFIED, updatedErr.status)
    }

    @Test
    fun `5_failed_repair_triggers_automatic_rollback_and_anti_loop`() = runBlocking {
        var restoredConfig: PlatformConfig? = null
        val initialConfig = PlatformConfig(latestVersion = "1.0.0", imageCost = 5L)

        val err = AutoSystemMonitor.reportError(
            subsystem = SystemSubsystem.VIDEO_STUDIO,
            category = ErrorCategory.VIDEO_STUDIO_ERROR,
            severity = ErrorSeverity.MEDIUM,
            title = "فشل مؤقت في استوديو الفيديو",
            rawMessage = "Transient pipeline glitch",
            affectedModule = "MediaStudiosScreen"
        )

        val ctx = RuntimeStateContext(
            platformConfig = initialConfig,
            conversationsCount = 5,
            projectsCount = 4,
            ownerCredits = 500L,
            onRestoreConfig = { restoredConfig = it }
        )

        // Force sandbox verification failure
        val attempts = MalikSelfRepair.runRepairCycle(
            stateContext = ctx,
            sandboxExecutor = { _, _ -> false }
        )

        assertEquals(1, attempts.size)
        assertFalse(attempts.first().committed)
        assertTrue(attempts.first().rolledBack)
        assertEquals(initialConfig, restoredConfig)

        val afterFirstFail = AutoSystemMonitor.getAllErrors().first { it.id == err.id }
        assertEquals(RepairStatus.FAILED_ROLLED_BACK, afterFirstFail.status)
        assertEquals(1, afterFirstFail.retryCount)

        // Anti-loop: simulate reaching retry limit
        AutoSystemMonitor.updateErrorRecord(afterFirstFail.copy(status = RepairStatus.OPEN, retryCount = MalikSelfRepair.MAX_RETRIES_PER_ERROR))
        MalikSelfRepair.runRepairCycle(stateContext = ctx)
        val escalated = AutoSystemMonitor.getAllErrors().first { it.id == err.id }
        assertEquals(RepairStatus.NEEDS_OWNER_APPROVAL, escalated.status)
    }

    @Test
    fun `6_update_compatibility_test_and_untrusted_blocking`() {
        val ctx = RuntimeStateContext(
            platformConfig = PlatformConfig(),
            conversationsCount = 4,
            projectsCount = 3,
            ownerCredits = 200L
        )

        // Untrusted signature must be rejected
        val untrustedCfg = PlatformConfig(
            latestVersion = "1.2.0-beta",
            minSupportedVersion = "1.0.0",
            updateSignatureHash = "unverified_source_xyz"
        )
        val blockedResult = MalikAutoUpdate.applyVerifiedConfigUpdate(untrustedCfg, ctx)
        assertFalse(blockedResult.success)
        assertEquals("1.0.0", MalikAutoUpdate.currentActiveVersion.value)

        // Trusted & compatible beta update passes staging and activates
        val trustedCfg = PlatformConfig(
            latestVersion = "1.2.0-beta",
            minSupportedVersion = "1.0.0",
            updateSignatureHash = "malik_trusted_sig_v1_2_0",
            updateFeatures = "تحسين المراقبة",
            updateFixes = "إصلاح الاستقرار",
            updatePerfImprovements = "تسريع 20%"
        )
        val appliedResult = MalikAutoUpdate.applyVerifiedConfigUpdate(trustedCfg, ctx) { true }
        assertTrue(appliedResult.success)
        assertEquals("1.2.0-beta", MalikAutoUpdate.currentActiveVersion.value)
    }

    @Test
    fun `7_preserves_user_chats_and_projects_against_data_loss`() {
        val snapshot = MalikSelfRepair.createSnapshot(
            RuntimeStateContext(
                platformConfig = PlatformConfig(),
                conversationsCount = 10,
                projectsCount = 6,
                ownerCredits = 100L
            )
        )
        val check = SystemSafetyGuard.verifyDataAndSecurityInvariants(
            preSnapshot = snapshot,
            currentConversationsCount = 9, // data loss!
            currentProjectsCount = 6,
            currentOwnerCredits = 100L,
            currentConfig = PlatformConfig()
        )
        assertEquals(SafetyDecision.BLOCKED, check.decision)
    }

    @Test
    fun `8_protects_owner_permissions_and_blocks_destructive_actions`() {
        val roleEscalation = SystemSafetyGuard.validateProposedAction(RepairActionType.MODIFY_OWNER_ROLE, "grant owner", ownerApproved = true)
        assertEquals(SafetyDecision.BLOCKED, roleEscalation.decision)

        val deleteDb = SystemSafetyGuard.validateProposedAction(RepairActionType.DELETE_DATABASE, "drop database", ownerApproved = true)
        assertEquals(SafetyDecision.BLOCKED, deleteDb.decision)

        val disableSec = SystemSafetyGuard.validateProposedAction(RepairActionType.DISABLE_SECURITY, "disable firestore rules", ownerApproved = false)
        assertEquals(SafetyDecision.BLOCKED, disableSec.decision)
    }

    @Test
    fun `9_protects_credits_and_service_prices_without_owner_approval`() {
        val creditModNoApproval = SystemSafetyGuard.validateProposedAction(RepairActionType.MODIFY_CREDITS, ownerApproved = false)
        assertEquals(SafetyDecision.NEEDS_OWNER_APPROVAL, creditModNoApproval.decision)

        val priceModNoApproval = SystemSafetyGuard.validateProposedAction(RepairActionType.MODIFY_PRICES, ownerApproved = false)
        assertEquals(SafetyDecision.NEEDS_OWNER_APPROVAL, priceModNoApproval.decision)

        val snapshot = MalikSelfRepair.createSnapshot(
            RuntimeStateContext(platformConfig = PlatformConfig(imageCost = 5L), ownerCredits = 500L)
        )
        val priceTamperCheck = SystemSafetyGuard.verifyDataAndSecurityInvariants(
            preSnapshot = snapshot,
            currentConversationsCount = 0,
            currentProjectsCount = 0,
            currentOwnerCredits = 500L,
            currentConfig = PlatformConfig(imageCost = 1L),
            ownerApprovedBillingChange = false
        )
        assertEquals(SafetyDecision.BLOCKED, priceTamperCheck.decision)
    }

    @Test
    fun `10_no_api_keys_or_secrets_leaked_in_logs`() {
        val raw = "Failed calling endpoint with key=AIzaSyDummySecretKey1234567890123456 and Bearer tok_abc123456789"
        val sanitized = SystemSafetyGuard.sanitizeSensitiveData(raw)
        assertFalse(sanitized.contains("AIzaSyDummySecretKey"))
        assertFalse(sanitized.contains("tok_abc123456789"))
        assertTrue(sanitized.contains("[REDACTED_KEY]"))
        assertTrue(sanitized.contains("[REDACTED_TOKEN]"))
    }

    @Test
    fun `11_and_12_kill_switch_stops_auto_repair_and_evolution_generates_insights`() = runBlocking {
        AutoSystemMonitor.reportError(
            subsystem = SystemSubsystem.AI_PRIMARY,
            category = ErrorCategory.RESPONSE_TIMEOUT,
            severity = ErrorSeverity.HIGH,
            title = "Primary timeout",
            rawMessage = "Timed out",
            affectedModule = "MalikAiEngine"
        )

        // Activate Kill Switch
        MalikSelfRepair.emergencyKillSwitch()
        assertFalse(AutoSystemMonitor.autoRepairEnabled.value)

        val attemptsWhileKilled = MalikSelfRepair.runRepairCycle(RuntimeStateContext())
        assertTrue(attemptsWhileKilled.isEmpty())

        // Evolution analysis produces non-empty recommendations
        val decisions = SelfEvolutionAdvisor.runEvolutionAnalysis(
            subsystems = AutoSystemMonitor.subsystemsFlow.value,
            healthReport = AutoSystemMonitor.latestHealthReport.value
        )
        assertTrue(decisions.isNotEmpty())
    }
}
