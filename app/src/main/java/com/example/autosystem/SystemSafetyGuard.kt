package com.example.autosystem

/**
 * Enforces Section 7: System Safety Guardrails (Hard Blocks, Owner Approval Gates, Secret Redaction).
 */
object SystemSafetyGuard {

    private val apiKeyRegex = Regex("""AIza[0-9A-Za-z\-_]{20,}""")
    private val openAiOrGenericKeyRegex = Regex("""\b(sk-[A-Za-z0-9\-_]{16,}|ghp_[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9\-]{10,})""")
    private val bearerRegex = Regex("""(?i)(Bearer\s+)[A-Za-z0-9\-._~+/]+=*""")
    private val jwtRegex = Regex("""eyJ[A-Za-z0-9\-_]+\.eyJ[A-Za-z0-9\-_]+\.[A-Za-z0-9\-_]+""")
    private val secretParamRegex = Regex("""(?i)(api_?key|secret|password|token|private_?key)\s*[:=]\s*['"]?([^\s'"&;]+)['"]?""")

    fun sanitizeSensitiveData(input: String): String {
        if (input.isBlank()) return input
        return input
            .replace(apiKeyRegex, "[REDACTED_KEY]")
            .replace(openAiOrGenericKeyRegex, "[REDACTED_SECRET]")
            .replace(bearerRegex, "$1[REDACTED_TOKEN]")
            .replace(jwtRegex, "[REDACTED_JWT]")
            .replace(secretParamRegex) { match -> "${match.groupValues[1]}=[REDACTED]" }
    }

    fun containsSensitiveSecret(input: String): Boolean {
        return apiKeyRegex.containsMatchIn(input) ||
            openAiOrGenericKeyRegex.containsMatchIn(input) ||
            bearerRegex.containsMatchIn(input) ||
            jwtRegex.containsMatchIn(input) ||
            secretParamRegex.containsMatchIn(input)
    }

    fun validateProposedAction(
        actionType: RepairActionType,
        targetDescription: String = "",
        ownerApproved: Boolean = false
    ): SafetyValidationResult {
        val lowerTarget = targetDescription.lowercase()

        // Hard-blocked destructive or security-compromising patterns regardless of actionType
        if (
            actionType == RepairActionType.DELETE_DATABASE ||
            actionType == RepairActionType.DELETE_ACCOUNTS ||
            actionType == RepairActionType.DELETE_CHATS ||
            actionType == RepairActionType.DELETE_PROJECTS ||
            actionType == RepairActionType.CHANGE_PASSWORD ||
            actionType == RepairActionType.MODIFY_OWNER_ROLE ||
            actionType == RepairActionType.DISABLE_SECURITY ||
            actionType == RepairActionType.RUN_UNTRUSTED_COMMAND ||
            actionType == RepairActionType.EXPOSE_SECRETS ||
            lowerTarget.contains("drop table") ||
            lowerTarget.contains("delete all users") ||
            lowerTarget.contains("disable firestore rules") ||
            lowerTarget.contains("rm -rf")
        ) {
            return SafetyValidationResult(
                decision = SafetyDecision.BLOCKED,
                reasonAr = "ممنوع تلقائياً بموجب حواجز الأمان: لا يُسمح بحذف البيانات أو تغيير الصلاحيات/الأمان أو تنفيذ أوامر غير موثوقة."
            )
        }

        // Sensitive actions that strictly require Owner approval
        if (
            actionType == RepairActionType.MODIFY_CREDITS ||
            actionType == RepairActionType.MODIFY_PRICES ||
            actionType == RepairActionType.MODIFY_CRITICAL_CONFIG ||
            actionType == RepairActionType.CRITICAL_FILE_OR_ARCH_CHANGE
        ) {
            return if (ownerApproved) {
                SafetyValidationResult(
                    decision = SafetyDecision.ALLOWED_AUTO,
                    reasonAr = "تم التحقق من موافقة المالك الصريحة على هذا الإجراء الحساس."
                )
            } else {
                SafetyValidationResult(
                    decision = SafetyDecision.NEEDS_OWNER_APPROVAL,
                    reasonAr = "يتطلب هذا الإجراء الحساس (العملات/الأسعار/الإعدادات الحرجة) موافقة المالك صراحةً."
                )
            }
        }

        return SafetyValidationResult(
            decision = SafetyDecision.ALLOWED_AUTO,
            reasonAr = "إجراء إصلاح تشغيلي منخفض المخاطر ومصرّح به تلقائياً."
        )
    }

    /**
     * Verifies critical user-owned invariants before and after any repair/update cycle.
     */
    fun verifyDataAndSecurityInvariants(
        preSnapshot: SystemSnapshot,
        currentConversationsCount: Int,
        currentProjectsCount: Int,
        currentOwnerCredits: Long,
        currentConfig: com.example.data.model.PlatformConfig,
        ownerApprovedBillingChange: Boolean = false
    ): SafetyValidationResult {
        if (currentConversationsCount < preSnapshot.protectedConversationsCount) {
            return SafetyValidationResult(
                SafetyDecision.BLOCKED,
                "تم رصد فقدان محتمل في محادثات المستخدمين! تفعيل التراجع الفوري."
            )
        }
        if (currentProjectsCount < preSnapshot.protectedProjectsCount) {
            return SafetyValidationResult(
                SafetyDecision.BLOCKED,
                "تم رصد فقدان محتمل في مشاريع المستخدمين! تفعيل التراجع الفوري."
            )
        }
        if (!ownerApprovedBillingChange) {
            if (currentOwnerCredits < preSnapshot.ownerCreditsBaseline) {
                return SafetyValidationResult(
                    SafetyDecision.BLOCKED,
                    "تغيّر غير مصرح به في رصيد العملات بدون موافقة المالك!"
                )
            }
            val preCfg = preSnapshot.platformConfig
            if (
                currentConfig.chatCost != preCfg.chatCost ||
                currentConfig.imageCost != preCfg.imageCost ||
                currentConfig.videoCost != preCfg.videoCost ||
                currentConfig.musicCost != preCfg.musicCost ||
                currentConfig.gameCost != preCfg.gameCost ||
                currentConfig.robloxCost != preCfg.robloxCost
            ) {
                return SafetyValidationResult(
                    SafetyDecision.BLOCKED,
                    "تغيّر غير مصرح به في أسعار الخدمات بدون موافقة المالك!"
                )
            }
        }
        return SafetyValidationResult(
            SafetyDecision.ALLOWED_AUTO,
            "جميع بيانات المستخدمين والمحادثات والمشاريع والعملات والأسعار محفوظة وسليمة."
        )
    }
}
