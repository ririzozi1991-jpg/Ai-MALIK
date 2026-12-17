package com.example.data.repository

import com.example.autosystem.AutoSystemMonitor
import com.example.autosystem.ErrorCategory
import com.example.autosystem.ErrorSeverity
import com.example.autosystem.SystemSubsystem
import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.model.*
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private const val TAG = "FirestoreRepo"

class FirestoreRepository(private val dbOrNull: FirebaseFirestore?) {

    private val db: FirebaseFirestore
        get() = dbOrNull ?: throw IllegalStateException("Firebase is not initialized")

    constructor(context: Context) : this(
        if (com.google.firebase.FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        } else {
            null
        }
    )

    private val authOrNull: com.google.firebase.auth.FirebaseAuth?
        get() = if (dbOrNull != null) runCatching { Firebase.auth }.getOrNull() else null

    private val auth: com.google.firebase.auth.FirebaseAuth
        get() = authOrNull ?: throw IllegalStateException("Firebase Auth is not initialized")

    val OWNER_EMAIL = "ririzozi1991@gmail.com"

    fun isCurrentUserOwner(): Boolean {
        val current = authOrNull?.currentUser ?: return true // In guest/offline mode, grant owner access
        return current.email?.equals(OWNER_EMAIL, ignoreCase = true) == true
    }

    private val guestProfile = kotlinx.coroutines.flow.MutableStateFlow(
        UserProfile(
            userId = "guest_user",
            email = "guest@malik.ai",
            displayName = "زائر MALIK AI",
            credits = 99999L,
            plan = "ULTRA",
            role = "owner"
        )
    )

    private val guestConversations = kotlinx.coroutines.flow.MutableStateFlow<List<Conversation>>(emptyList())
    private val guestMessages = mutableMapOf<String, kotlinx.coroutines.flow.MutableStateFlow<List<ChatMessage>>>()
    private val guestProjects = kotlinx.coroutines.flow.MutableStateFlow<List<WorkspaceProject>>(emptyList())
    private val guestTransactions = kotlinx.coroutines.flow.MutableStateFlow<List<CreditTransaction>>(emptyList())
    private val guestAutoLogs = kotlinx.coroutines.flow.MutableStateFlow<List<AutoSystemLogRecord>>(emptyList())
    private val guestHealthReports = kotlinx.coroutines.flow.MutableStateFlow<List<HealthReportRecord>>(emptyList())
    private val guestConfig = kotlinx.coroutines.flow.MutableStateFlow(PlatformConfig())
    private val guestSiteMeta = kotlinx.coroutines.flow.MutableStateFlow(PublicSiteContentRecord())
    private val guestSupportTickets = kotlinx.coroutines.flow.MutableStateFlow<List<SupportTicketRecord>>(emptyList())

    // 1. Observe User Profile
    fun observeProfile(userId: String): Flow<UserProfile?> = callbackFlow {
        if (userId == "guest_user" || authOrNull?.currentUser == null) {
            val job = launch {
                guestProfile.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        if (userId.isBlank()) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val docRef = db.collection("users").document(userId)
        val listener = docRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Error observing profile: ${error.message}")
                trySend(null)
                return@addSnapshotListener
            }
            if (snapshot != null && snapshot.exists()) {
                val profile = snapshot.toObject(UserProfile::class.java)
                trySend(profile)
            } else {
                trySend(null)
            }
        }
        awaitClose { listener.remove() }
    }

    // 2. Initialize or fetch user profile on login
    suspend fun getOrCreateProfile(userId: String, email: String, displayName: String): Result<UserProfile> {
        if (userId == "guest_user") {
            return Result.success(guestProfile.value)
        }
        return try {
            val docRef = db.collection("users").document(userId)
            val snapshot = docRef.get().await()
            val isOwnerAccount = email.equals(OWNER_EMAIL, ignoreCase = true)
            
            if (snapshot.exists()) {
                val existing = snapshot.toObject(UserProfile::class.java)!!
                // If owner, ensure unlimited high credit count and role
                if (isOwnerAccount && (existing.role != "owner" || existing.credits < 100000L)) {
                    val updated = mapOf(
                        "role" to "owner",
                        "plan" to "ULTRA",
                        "credits" to 1000000L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    docRef.update(updated).await()
                    Result.success(existing.copy(role = "owner", plan = "ULTRA", credits = 1000000L))
                } else {
                    Result.success(existing)
                }
            } else {
                val newProfile = UserProfile(
                    userId = userId,
                    email = email,
                    displayName = displayName.ifBlank { "User" },
                    credits = if (isOwnerAccount) 1000000L else 25L,
                    plan = if (isOwnerAccount) "ULTRA" else "FREE",
                    role = if (isOwnerAccount) "owner" else "user",
                    preferredLanguage = "ar"
                )
                val payload = mapOf(
                    "userId" to userId,
                    "email" to email,
                    "displayName" to newProfile.displayName,
                    "credits" to newProfile.credits,
                    "plan" to newProfile.plan,
                    "role" to newProfile.role,
                    "preferredLanguage" to "ar",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
                Result.success(newProfile)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed in getOrCreateProfile: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 3. Deduct credits for an operation (owner is exempt!)
    suspend fun deductCreditsIfAllowed(userId: String, cost: Long, operation: String): Result<Boolean> {
        if (cost <= 0L) return Result.success(true)
        if (isCurrentUserOwner()) return Result.success(true)

        return try {
            val docRef = db.collection("users").document(userId)
            db.runTransaction { transaction ->
                val snapshot = transaction.get(docRef)
                val currentCredits = (snapshot.get("credits") as? Number)?.toLong() ?: 0L
                if (currentCredits < cost) {
                    throw IllegalStateException("Insufficient credits: Required $cost, available $currentCredits")
                }
                transaction.update(
                    docRef,
                    mapOf(
                        "credits" to (currentCredits - cost),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()

            // Record transaction audit trail
            val txDoc = db.collection("users").document(userId).collection("transactions").document()
            txDoc.set(
                mapOf(
                    "userId" to userId,
                    "amount" to -cost,
                    "operation" to operation,
                    "status" to "SUCCESS",
                    "timestamp" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Credit deduction failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 4. Grant credits (e.g. by owner or bonus)
    suspend fun grantCredits(userId: String, amount: Long, reason: String): Result<Unit> {
        if (userId == "guest_user") {
            val cur = guestProfile.value
            guestProfile.value = cur.copy(credits = cur.credits + amount)
            val tx = CreditTransaction(
                id = "guest_tx_${System.currentTimeMillis()}",
                userId = "guest_user",
                amount = amount,
                operation = reason,
                status = "SUCCESS"
            )
            guestTransactions.value = listOf(tx) + guestTransactions.value
            return Result.success(Unit)
        }
        return try {
            val docRef = db.collection("users").document(userId)
            docRef.update(
                mapOf(
                    "credits" to FieldValue.increment(amount),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val txDoc = db.collection("users").document(userId).collection("transactions").document()
            txDoc.set(
                mapOf(
                    "userId" to userId,
                    "amount" to amount,
                    "operation" to reason,
                    "status" to "SUCCESS",
                    "timestamp" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to grant credits: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 5. Update user plan
    suspend fun updateUserPlan(userId: String, plan: String): Result<Unit> {
        if (userId == "guest_user") {
            val cur = guestProfile.value
            guestProfile.value = cur.copy(plan = plan)
            return Result.success(Unit)
        }
        return try {
            val docRef = db.collection("users").document(userId)
            docRef.update(
                mapOf(
                    "plan" to plan,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update user plan", e)
            Result.failure(e)
        }
    }

    // 6. Observe Conversations
    fun observeConversations(userId: String): Flow<List<Conversation>> = callbackFlow {
        if (userId == "guest_user") {
            val job = launch {
                guestConversations.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = db.collection("users").document(userId)
            .collection("conversations")
            .orderBy("updatedAt", Query.Direction.DESCENDING)

        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing conversations: ${error.message}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { it.toObject(Conversation::class.java) } ?: emptyList()
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    // 7. Create Conversation
    suspend fun createConversation(userId: String, title: String, folder: String = "General"): Result<String> {
        if (userId == "guest_user") {
            val newId = "guest_conv_${System.currentTimeMillis()}"
            val conv = Conversation(id = newId, userId = "guest_user", title = title, folder = folder)
            guestConversations.value = listOf(conv) + guestConversations.value
            return Result.success(newId)
        }
        val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.BACKEND_FIRESTORE, "CreateConversation")
        val started = System.currentTimeMillis()
        return try {
            val docRef = db.collection("users").document(userId)
                .collection("conversations").document()
            val payload = mapOf(
                "userId" to userId,
                "title" to title.take(200),
                "folder" to folder.take(100),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            AutoSystemMonitor.completeTask(taskId, SystemSubsystem.BACKEND_FIRESTORE, System.currentTimeMillis() - started, true)
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            AutoSystemMonitor.completeTask(taskId, SystemSubsystem.BACKEND_FIRESTORE, System.currentTimeMillis() - started, true)
            throw e
        } catch (e: Exception) {
            AutoSystemMonitor.completeTask(taskId, SystemSubsystem.BACKEND_FIRESTORE, System.currentTimeMillis() - started, false, e.message)
            AutoSystemMonitor.reportError(
                subsystem = SystemSubsystem.BACKEND_FIRESTORE,
                category = ErrorCategory.CHAT_SAVE_FAILURE,
                severity = ErrorSeverity.HIGH,
                title = "فشل حفظ أو إنشاء المحادثة",
                rawMessage = e.message ?: "Conversation creation failed",
                affectedModule = "FirestoreRepository.createConversation"
            )
            Log.e(TAG, "Failed to create conversation: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 8. Observe Messages in Conversation
    fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> = callbackFlow {
        if (userId == "guest_user") {
            val flow = guestMessages.getOrPut(conversationId) {
                kotlinx.coroutines.flow.MutableStateFlow(emptyList())
            }
            val job = launch {
                flow.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        if (userId.isBlank() || conversationId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = db.collection("users").document(userId)
            .collection("conversations").document(conversationId)
            .collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)

        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing messages: ${error.message}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { it.toObject(ChatMessage::class.java) } ?: emptyList()
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    // 9. Add Message to Conversation
    suspend fun addMessage(
        userId: String,
        conversationId: String,
        role: String,
        content: String,
        attachmentType: String = "none",
        attachmentUrl: String = ""
    ): Result<Unit> {
        if (userId == "guest_user") {
            val flow = guestMessages.getOrPut(conversationId) {
                kotlinx.coroutines.flow.MutableStateFlow(emptyList())
            }
            val msg = ChatMessage(
                id = "guest_msg_${System.currentTimeMillis()}",
                userId = "guest_user",
                role = role,
                content = content,
                attachmentType = attachmentType,
                attachmentUrl = attachmentUrl
            )
            flow.value = flow.value + msg
            return Result.success(Unit)
        }
        return try {
            val convRef = db.collection("users").document(userId)
                .collection("conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()

            val msgPayload = mapOf(
                "userId" to userId,
                "role" to role,
                "content" to content,
                "attachmentType" to attachmentType,
                "attachmentUrl" to attachmentUrl,
                "timestamp" to FieldValue.serverTimestamp()
            )
            msgRef.set(msgPayload).await()

            // Update conversation updatedAt
            convRef.update("updatedAt", FieldValue.serverTimestamp()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add message: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 10. Observe Workspace Projects
    fun observeProjects(userId: String): Flow<List<WorkspaceProject>> = callbackFlow {
        if (userId == "guest_user") {
            val job = launch {
                guestProjects.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = db.collection("users").document(userId)
            .collection("projects")
            .orderBy("updatedAt", Query.Direction.DESCENDING)

        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing projects: ${error.message}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { it.toObject(WorkspaceProject::class.java) } ?: emptyList()
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    // 11. Save/Update Workspace Project
    suspend fun saveProject(userId: String, project: WorkspaceProject): Result<String> {
        if (userId == "guest_user") {
            val projId = project.id.ifBlank { "guest_proj_${System.currentTimeMillis()}" }
            val updated = project.copy(id = projId, userId = "guest_user")
            guestProjects.value = listOf(updated) + guestProjects.value.filter { it.id != projId }
            return Result.success(projId)
        }
        return try {
            val collection = db.collection("users").document(userId).collection("projects")
            val docRef = if (project.id.isBlank()) collection.document() else collection.document(project.id)
            val payload = mapOf(
                "userId" to userId,
                "name" to project.name.take(200),
                "description" to project.description.take(5000),
                "category" to project.category,
                "filesCount" to project.filesCount,
                "projectContent" to project.projectContent,
                "createdAt" to (project.createdAt ?: FieldValue.serverTimestamp()),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save project: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 12. Delete Project
    suspend fun deleteProject(userId: String, projectId: String): Result<Unit> {
        if (userId == "guest_user") {
            guestProjects.value = guestProjects.value.filter { it.id != projectId }
            return Result.success(Unit)
        }
        return try {
            db.collection("users").document(userId).collection("projects").document(projectId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete project", e)
            Result.failure(e)
        }
    }

    // 13. Observe Credit Transactions
    fun observeTransactions(userId: String): Flow<List<CreditTransaction>> = callbackFlow {
        if (userId == "guest_user" || authOrNull?.currentUser == null) {
            val job = launch {
                guestTransactions.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = db.collection("users").document(userId)
            .collection("transactions")
            .orderBy("timestamp", Query.Direction.DESCENDING)

        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing transactions: ${error.message}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { it.toObject(CreditTransaction::class.java) } ?: emptyList()
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    // 14. Observe Platform Configuration
    fun observeConfig(): Flow<PlatformConfig> = callbackFlow {
        if (authOrNull?.currentUser == null) {
            val job = launch {
                guestConfig.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        val docRef = db.collection("config").document("platform")
        val listener = docRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Config read error or not yet initialized: ${error.message}")
                trySend(PlatformConfig())
                return@addSnapshotListener
            }
            val config = snapshot?.toObject(PlatformConfig::class.java) ?: PlatformConfig()
            trySend(config)
        }
        awaitClose { listener.remove() }
    }

    // 15. Update Platform Configuration (Admin only)
    suspend fun updatePlatformConfig(config: PlatformConfig): Result<Unit> {
        if (authOrNull?.currentUser == null) {
            guestConfig.value = config
            return Result.success(Unit)
        }
        val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.BACKEND_FIRESTORE, "UpdatePlatformConfig")
        val started = System.currentTimeMillis()
        return try {
            val docRef = db.collection("config").document("platform")
            val payload = mapOf(
                "imageCost" to config.imageCost,
                "videoCost" to config.videoCost,
                "musicCost" to config.musicCost,
                "gameCost" to config.gameCost,
                "robloxCost" to config.robloxCost,
                "chatCost" to config.chatCost,
                "imageStudioEnabled" to config.imageStudioEnabled,
                "videoStudioEnabled" to config.videoStudioEnabled,
                "musicStudioEnabled" to config.musicStudioEnabled,
                "gameStudioEnabled" to config.gameStudioEnabled,
                "robloxStudioEnabled" to config.robloxStudioEnabled,
                "designStudioEnabled" to config.designStudioEnabled,
                "latestVersion" to config.latestVersion,
                "updateNotes" to config.updateNotes,
                "autoSystemEnabled" to config.autoSystemEnabled,
                "autoRepairEnabled" to config.autoRepairEnabled,
                "autoUpdateEnabled" to config.autoUpdateEnabled,
                "minSupportedVersion" to config.minSupportedVersion,
                "updateSignatureHash" to config.updateSignatureHash,
                "updateFeatures" to config.updateFeatures,
                "updateFixes" to config.updateFixes,
                "updatePerfImprovements" to config.updatePerfImprovements,
                "websiteHeroTitle" to config.websiteHeroTitle,
                "websiteHeroSubtitle" to config.websiteHeroSubtitle,
                "websiteAnnouncement" to config.websiteAnnouncement,
                "websiteApkAvailable" to config.websiteApkAvailable,
                "websiteApkDownloadUrl" to config.websiteApkDownloadUrl,
                "websiteApkSize" to config.websiteApkSize,
                "websiteApkReleaseDate" to config.websiteApkReleaseDate,
                "websiteMaintenanceMode" to config.websiteMaintenanceMode,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            AutoSystemMonitor.completeTask(taskId, SystemSubsystem.BACKEND_FIRESTORE, System.currentTimeMillis() - started, true)
            Result.success(Unit)
        } catch (e: CancellationException) {
            AutoSystemMonitor.completeTask(taskId, SystemSubsystem.BACKEND_FIRESTORE, System.currentTimeMillis() - started, true)
            throw e
        } catch (e: Exception) {
            AutoSystemMonitor.completeTask(taskId, SystemSubsystem.BACKEND_FIRESTORE, System.currentTimeMillis() - started, false, e.message)
            Log.e(TAG, "Failed to update platform config: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 16. Observe MALIK AUTO SYSTEM Audit Logs
    fun observeAutoSystemLogs(userId: String): Flow<List<AutoSystemLogRecord>> = callbackFlow {
        if (userId == "guest_user" || authOrNull?.currentUser == null) {
            val job = launch {
                guestAutoLogs.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = db.collection("users").document(userId)
            .collection("auto_logs")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(50)

        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing auto_logs: ${error.message}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { it.toObject(AutoSystemLogRecord::class.java) } ?: emptyList()
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    // 17. Save MALIK AUTO SYSTEM Audit Log
    suspend fun saveAutoSystemLog(userId: String, record: AutoSystemLogRecord): Result<String> {
        if (userId == "guest_user" || authOrNull?.currentUser == null) {
            val logId = record.id.ifBlank { "guest_log_${System.currentTimeMillis()}" }
            val updated = record.copy(id = logId, userId = userId)
            guestAutoLogs.value = (listOf(updated) + guestAutoLogs.value.filter { it.id != logId }).take(50)
            return Result.success(logId)
        }
        return try {
            val col = db.collection("users").document(userId).collection("auto_logs")
            val docRef = if (record.id.isBlank()) col.document() else col.document(record.id)
            val payload = mapOf(
                "userId" to userId,
                "logType" to record.logType,
                "subsystem" to record.subsystem.take(64),
                "severity" to record.severity,
                "status" to record.status,
                "title" to record.title.take(200),
                "summary" to record.summary.take(10000),
                "affectedModule" to record.affectedModule.take(200),
                "snapshotId" to record.snapshotId.take(128),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save auto system log: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 18. Observe Periodic System Health Reports
    fun observeHealthReports(userId: String): Flow<List<HealthReportRecord>> = callbackFlow {
        if (userId == "guest_user" || authOrNull?.currentUser == null) {
            val job = launch {
                guestHealthReports.collect { trySend(it) }
            }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        if (userId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = db.collection("users").document(userId)
            .collection("health_reports")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(20)

        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing health_reports: ${error.message}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { it.toObject(HealthReportRecord::class.java) } ?: emptyList()
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    // 19. Save Immutable System Health Report
    suspend fun saveHealthReport(userId: String, report: HealthReportRecord): Result<String> {
        if (userId == "guest_user" || authOrNull?.currentUser == null) {
            val repId = report.id.ifBlank { "guest_rep_${System.currentTimeMillis()}" }
            guestHealthReports.value = (listOf(report.copy(id = repId, userId = userId)) + guestHealthReports.value).take(20)
            return Result.success(repId)
        }
        return try {
            val docRef = db.collection("users").document(userId).collection("health_reports").document()
            val payload = mapOf(
                "userId" to userId,
                "overallStatus" to report.overallStatus,
                "healthScore" to report.healthScore,
                "detectedCount" to report.detectedCount,
                "fixedCount" to report.fixedCount,
                "needsOwnerCount" to report.needsOwnerCount,
                "avgLatencyMs" to report.avgLatencyMs,
                "memoryUsagePercent" to report.memoryUsagePercent,
                "summary" to report.summary.take(5000),
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save health report: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 20. Observe Public Website Metadata (Shared between Android Owner Panel & Official Website)
    fun observePublicSiteMeta(): Flow<PublicSiteContentRecord> = callbackFlow {
        if (authOrNull?.currentUser == null) {
            val job = launch { guestSiteMeta.collect { trySend(it) } }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        val docRef = db.collection("public_content").document("site_meta")
        val listener = docRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing public_content/site_meta: ${error.message}")
                trySend(PublicSiteContentRecord())
                return@addSnapshotListener
            }
            trySend(snapshot?.toObject(PublicSiteContentRecord::class.java) ?: PublicSiteContentRecord())
        }
        awaitClose { listener.remove() }
    }

    // 21. Publish Public Website Metadata (Admin only)
    suspend fun publishPublicSiteMeta(meta: PublicSiteContentRecord): Result<Unit> {
        if (meta.apkAvailable && !meta.apkDownloadUrl.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Official APK URL must start with https://"))
        }
        if (authOrNull?.currentUser == null) {
            guestSiteMeta.value = meta
            return Result.success(Unit)
        }
        return try {
            val payload = mapOf(
                "heroTitleAr" to meta.heroTitleAr.take(300),
                "heroTitleEn" to meta.heroTitleEn.take(300),
                "heroSubtitleAr" to meta.heroSubtitleAr.take(1000),
                "heroSubtitleEn" to meta.heroSubtitleEn.take(1000),
                "announcementAr" to meta.announcementAr.take(1000),
                "announcementEn" to meta.announcementEn.take(1000),
                "latestVersion" to meta.latestVersion.take(50),
                "apkAvailable" to meta.apkAvailable,
                "apkDownloadUrl" to meta.apkDownloadUrl.take(2048),
                "apkSize" to meta.apkSize.take(64),
                "apkReleaseDate" to meta.apkReleaseDate.take(64),
                "updateFeatures" to meta.updateFeatures.take(3000),
                "updateFixes" to meta.updateFixes.take(3000),
                "updatePerfImprovements" to meta.updatePerfImprovements.take(3000),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("public_content").document("site_meta").set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to publish site_meta: ${e.message}", e)
            Result.failure(e)
        }
    }

    // 22. Observe Support Tickets (All tickets for Owner, or user's own tickets)
    fun observeSupportTickets(userId: String, forOwner: Boolean): Flow<List<SupportTicketRecord>> = callbackFlow {
        if (userId == "guest_user" || authOrNull?.currentUser == null) {
            val job = launch { guestSupportTickets.collect { trySend(it) } }
            awaitClose { job.cancel() }
            return@callbackFlow
        }
        val query: Query = if (forOwner && isCurrentUserOwner()) {
            db.collectionGroup("support_tickets")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
        } else {
            db.collection("users").document(userId)
                .collection("support_tickets")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
        }
        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Notice observing support tickets: ${error.message}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snapshot?.documents?.mapNotNull { it.toObject(SupportTicketRecord::class.java) } ?: emptyList()
            trySend(list)
        }
        awaitClose { listener.remove() }
    }

    // 23. Owner Reply to Support Ticket
    suspend fun replyToSupportTicket(
        ticketOwnerUid: String,
        ticketId: String,
        newStatus: String,
        replyText: String
    ): Result<Unit> {
        if (authOrNull?.currentUser == null) {
            guestSupportTickets.value = guestSupportTickets.value.map {
                if (it.id == ticketId) it.copy(status = newStatus, ownerReply = replyText) else it
            }
            return Result.success(Unit)
        }
        return try {
            db.collection("users").document(ticketOwnerUid)
                .collection("support_tickets").document(ticketId)
                .update(
                    mapOf(
                        "status" to newStatus,
                        "ownerReply" to replyText.take(5000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to reply to support ticket: ${e.message}", e)
            Result.failure(e)
        }
    }
}
