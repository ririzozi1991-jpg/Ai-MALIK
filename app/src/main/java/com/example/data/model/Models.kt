package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val credits: Long = 25L,
    val plan: String = "FREE", // FREE, PLUS, PRO, ULTRA
    val role: String = "user", // user, owner
    val preferredLanguage: String = "ar",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val folder: String = "General",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user", // user, model, system
    val content: String = "",
    val attachmentType: String = "none", // none, image, document, code
    val attachmentUrl: String = "",
    @ServerTimestamp val timestamp: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkspaceProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = "GENERAL", // GENERAL, GAME, ROBLOX, DESIGN, MUSIC, VIDEO
    val filesCount: Long = 0L,
    val projectContent: String = "", // JSON or markdown files structure
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CreditTransaction(
    @DocumentId val id: String = "",
    val userId: String = "",
    val amount: Long = 0L,
    val operation: String = "",
    val status: String = "SUCCESS",
    @ServerTimestamp val timestamp: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PlatformConfig(
    val imageCost: Long = 5L,
    val videoCost: Long = 15L,
    val musicCost: Long = 8L,
    val gameCost: Long = 12L,
    val robloxCost: Long = 12L,
    val chatCost: Long = 1L,
    val imageStudioEnabled: Boolean = true,
    val videoStudioEnabled: Boolean = true,
    val musicStudioEnabled: Boolean = true,
    val gameStudioEnabled: Boolean = true,
    val robloxStudioEnabled: Boolean = true,
    val designStudioEnabled: Boolean = true,
    val latestVersion: String = "1.0.0",
    val updateNotes: String = "Initial Sovereign Release of MALIK AI Platform",
    val autoSystemEnabled: Boolean = true,
    val autoRepairEnabled: Boolean = true,
    val autoUpdateEnabled: Boolean = true,
    val minSupportedVersion: String = "1.0.0",
    val updateSignatureHash: String = "malik_trusted_sig_v1",
    val updateFeatures: String = "نظام MALIK AUTO SYSTEM للمراقبة والإصلاح الذاتي",
    val updateFixes: String = "تحسين استقرار الجلسات وحماية الرصيد",
    val updatePerfImprovements: String = "تسريع الاستجابة وتبديل المزودين تلقائياً",
    val websiteHeroTitle: String = "MALIK AI — عالمك الإبداعي في منصة واحدة",
    val websiteHeroSubtitle: String = "مساعد ذكاء اصطناعي واحد يجمع المحادثة والبرمجة والإبداع وصناعة المحتوى والمشاريع في منصة واحدة.",
    val websiteAnnouncement: String = "",
    val websiteApkAvailable: Boolean = false,
    val websiteApkDownloadUrl: String = "",
    val websiteApkSize: String = "—",
    val websiteApkReleaseDate: String = "COMING SOON",
    val websiteMaintenanceMode: Boolean = false,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublicSiteContentRecord(
    @DocumentId val id: String = "site_meta",
    val heroTitleAr: String = "MALIK AI — عالمك الإبداعي في منصة واحدة",
    val heroTitleEn: String = "Your AI. Your Creative World.",
    val heroSubtitleAr: String = "مساعد ذكاء اصطناعي واحد يجمع المحادثة والبرمجة والإبداع وصناعة المحتوى والمشاريع في منصة واحدة.",
    val heroSubtitleEn: String = "One unified AI assistant combining chat, software engineering, creative studios, and project workspace in a single platform.",
    val announcementAr: String = "",
    val announcementEn: String = "",
    val latestVersion: String = "1.0.0",
    val apkAvailable: Boolean = false,
    val apkDownloadUrl: String = "",
    val apkSize: String = "—",
    val apkReleaseDate: String = "COMING SOON",
    val updateFeatures: String = "",
    val updateFixes: String = "",
    val updatePerfImprovements: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SupportTicketRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val subject: String = "",
    val category: String = "other",
    val message: String = "",
    val status: String = "OPEN",
    val ownerReply: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AutoSystemLogRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val logType: String = "ERROR_DETECTED",
    val subsystem: String = "BACKEND_FIRESTORE",
    val severity: String = "LOW",
    val status: String = "OPEN",
    val title: String = "",
    val summary: String = "",
    val affectedModule: String = "",
    val snapshotId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class HealthReportRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val overallStatus: String = "HEALTHY",
    val healthScore: Long = 100L,
    val detectedCount: Long = 0L,
    val fixedCount: Long = 0L,
    val needsOwnerCount: Long = 0L,
    val avgLatencyMs: Long = 0L,
    val memoryUsagePercent: Long = 0L,
    val summary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)
