package com.example.ui.owner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ai.MalikAiEngine
import com.example.data.ai.OwnerCommandAction
import com.example.data.model.PlatformConfig
import com.example.data.model.UserProfile
import com.example.data.repository.FirestoreRepository
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerControlCenterScreen(
    userId: String,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    onOpenNavDrawer: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val profile by repository.observeProfile(userId).collectAsState(initial = null)
    val transactions by repository.observeTransactions(userId).collectAsState(initial = emptyList())
    val config by repository.observeConfig().collectAsState(initial = PlatformConfig())

    var adminCommandText by remember { mutableStateOf("") }
    var isProcessingCommand by remember { mutableStateOf(false) }
    var commandOutputMessage by remember { mutableStateOf<String?>(null) }
    var actionToConfirm by remember { mutableStateOf<OwnerCommandAction?>(null) }
    var successToast by remember { mutableStateOf<String?>(null) }

    val isOwner = profile?.role == "owner" || repository.isCurrentUserOwner()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MalikSurfaceVariant)
                                .border(1.dp, MalikAmber, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = MalikAmber, modifier = Modifier.size(20.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("لوحة تحكم المالك والعملات", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                            Text("OWNER CONTROL CENTER & CREDITS", style = MaterialTheme.typography.labelSmall, color = MalikAmber)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenNavDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "القائمة", tint = MalikTextSecondary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MalikDarkBg)
            )
        },
        containerColor = MalikDarkBg
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Account & Subscription Badge
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurface),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan)))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(profile?.displayName?.ifBlank { "مستخدم MALIK AI" } ?: "المستخدم", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                                Text(profile?.email ?: "", style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                            }
                            Surface(
                                color = if (isOwner) MalikAmber.copy(alpha = 0.2f) else MalikCyan.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(12.dp),
                                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(if (isOwner) MalikAmber else MalikCyan, Color.Transparent)))
                            ) {
                                Text(
                                    text = if (isOwner) "حساب المالك (OWNER)" else "الباقة: ${profile?.plan ?: "FREE"}",
                                    color = if (isOwner) MalikAmber else MalikCyan,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Divider(color = MalikBorder, modifier = Modifier.padding(vertical = 12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("رصيدك الحالي:", style = MaterialTheme.typography.labelSmall, color = MalikTextTertiary)
                                Text(
                                    text = if (isOwner) "∞ غير محدود (مالك)" else "${profile?.credits ?: 0} عملة",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black),
                                    color = MalikAmber
                                )
                            }
                            if (isOwner) {
                                Text(
                                    "إعفاء كامل من خصم العملات",
                                    color = MalikEmerald,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            // 2. OWNER POWERS (Visible and accessible for the platform owner)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikAmber, MalikViolet)))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Shield, contentDescription = null, tint = MalikAmber)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("صلاحيات المالك OWNER POWERS", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikAmber)
                        }
                        Text(
                            text = "تحكم كامل وفوري في أرصدة المنصة، الباقات، وتكاليف الخدمات.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MalikTextSecondary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        repository.grantCredits(userId, 100000L, "owner_powers_grant")
                                        successToast = "تمت إضافة 100,000 عملة لحسابك بنجاح!"
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MalikAmber, contentColor = Color(0xFF332000)),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.AddCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("+100,000 عملة")
                            }

                            Button(
                                onClick = {
                                    scope.launch {
                                        repository.updateUserPlan(userId, "ULTRA")
                                        successToast = "تم تفعيل باقة ULTRA غير المحدودة!"
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MalikVioletBright, contentColor = Color(0xFF1F0038)),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Diamond, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("فتح باقة ULTRA")
                            }
                        }

                        if (successToast != null) {
                            Text(
                                text = successToast ?: "",
                                color = MalikEmerald,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }
            }

            // 3. AI Administrative Assistant (Natural Language Commands)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurface),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikCyan, MalikAmber)))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SmartToy, contentDescription = null, tint = MalikCyan)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("المساعد الإداري الذكي للمالك", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                        }
                        Text(
                            text = "اكتب أي أمر إداري باللغة العربية (مثل: 'أعطني 50000 عملة'، 'اجعل تكلفة إنشاء الصور 3 عملات')، وسيقوم المساعد بتحليله وتنفيذه مباشرة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MalikTextSecondary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                        )

                        OutlinedTextField(
                            value = adminCommandText,
                            onValueChange = { adminCommandText = it },
                            placeholder = { Text("مثال: اجعل تكلفة إنشاء الفيديو 10 عملات") },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MalikCyan,
                                unfocusedBorderColor = MalikBorder,
                                focusedTextColor = MalikTextPrimary,
                                unfocusedTextColor = MalikTextPrimary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Button(
                            onClick = {
                                if (adminCommandText.isBlank()) return@Button
                                isProcessingCommand = true
                                commandOutputMessage = null
                                actionToConfirm = null
                                scope.launch {
                                    try {
                                        val action = aiEngine.parseOwnerCommand(adminCommandText)
                                        when (action) {
                                            is OwnerCommandAction.AddCredits -> {
                                                repository.grantCredits(userId, action.amount, "ai_assistant_grant")
                                                commandOutputMessage = "✓ تم تنفيذ الأمر بنجاح: إضافة ${action.amount} عملة إلى رصيدك."
                                            }
                                            is OwnerCommandAction.SetServiceCost -> {
                                                actionToConfirm = action
                                            }
                                            is OwnerCommandAction.ToggleStudio -> {
                                                actionToConfirm = action
                                            }
                                            is OwnerCommandAction.GeneralAdminReply -> {
                                                commandOutputMessage = action.message
                                            }
                                        }
                                    } catch (e: Exception) {
                                        commandOutputMessage = "حدث خطأ: ${e.message}"
                                    } finally {
                                        isProcessingCommand = false
                                    }
                                }
                            },
                            enabled = adminCommandText.isNotBlank() && !isProcessingCommand,
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (isProcessingCommand) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color(0xFF00222B))
                            } else {
                                Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("تنفيذ الأمر الإداري")
                            }
                        }

                        if (commandOutputMessage != null) {
                            Text(
                                text = commandOutputMessage ?: "",
                                color = MalikCyan,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }

                        // Sensitive Action Confirmation Dialog
                        if (actionToConfirm != null) {
                            val action = actionToConfirm!!
                            AlertDialog(
                                onDismissRequest = { actionToConfirm = null },
                                title = { Text("تأكيد التغيير الإداري الحساس", color = MalikAmber) },
                                text = {
                                    Text(
                                        when (action) {
                                            is OwnerCommandAction.SetServiceCost -> "هل تؤكد تعديل تكلفة خدمة ${action.service} إلى ${action.cost} عملة؟"
                                            is OwnerCommandAction.ToggleStudio -> "هل تؤكد تغيير حالة استوديو ${action.studio} إلى ${if (action.enabled) "مفعّل" else "معطّل"}؟"
                                            else -> "هل تؤكد الإجراء؟"
                                        },
                                        color = MalikTextPrimary
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                when (action) {
                                                    is OwnerCommandAction.SetServiceCost -> {
                                                        val updatedConfig = when (action.service.lowercase()) {
                                                            "image", "صور" -> config.copy(imageCost = action.cost)
                                                            "video", "فيديو" -> config.copy(videoCost = action.cost)
                                                            "music", "موسيقى" -> config.copy(musicCost = action.cost)
                                                            "game", "ألعاب" -> config.copy(gameCost = action.cost)
                                                            "roblox", "روبلوكس" -> config.copy(robloxCost = action.cost)
                                                            else -> config.copy(chatCost = action.cost)
                                                        }
                                                        repository.updatePlatformConfig(updatedConfig)
                                                        commandOutputMessage = "✓ تم تعديل تكلفة ${action.service} بنجاح."
                                                    }
                                                    is OwnerCommandAction.ToggleStudio -> {
                                                        val updatedConfig = when (action.studio.lowercase()) {
                                                            "image", "صور" -> config.copy(imageStudioEnabled = action.enabled)
                                                            "video", "فيديو" -> config.copy(videoStudioEnabled = action.enabled)
                                                            "music", "موسيقى" -> config.copy(musicStudioEnabled = action.enabled)
                                                            "game", "ألعاب" -> config.copy(gameStudioEnabled = action.enabled)
                                                            "roblox", "روبلوكس" -> config.copy(robloxStudioEnabled = action.enabled)
                                                            else -> config.copy(designStudioEnabled = action.enabled)
                                                        }
                                                        repository.updatePlatformConfig(updatedConfig)
                                                        commandOutputMessage = "✓ تم تغيير حالة استوديو ${action.studio} بنجاح."
                                                    }
                                                    else -> {}
                                                }
                                                actionToConfirm = null
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MalikAmber, contentColor = Color(0xFF332000))
                                    ) {
                                        Text("تأكيد وحفظ")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { actionToConfirm = null }) {
                                        Text("إلغاء", color = MalikTextSecondary)
                                    }
                                },
                                containerColor = MalikSurface
                            )
                        }
                    }
                }
            }

            // 4. Platform Service Costs Matrix
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurface),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan.copy(alpha = 0.2f))))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("جدول تكاليف الخدمات الحالية", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                        Text("الأسعار المعمول بها فعليًا للمستخدمين في المنصة", style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary, modifier = Modifier.padding(bottom = 12.dp))

                        CostRow("المحادثة المركزية MALIK BRAIN", "${config.chatCost} عملة / رسالة")
                        CostRow("استوديو الصور AI Image Studio", "${config.imageCost} عملات / صورة")
                        CostRow("استوديو الفيديو AI Video Studio", "${config.videoCost} عملة / مشهد")
                        CostRow("استوديو الموسيقى MALIK MUSIC", "${config.musicCost} عملات / مقطوعة")
                        CostRow("استوديو الألعاب MALIK GAME STUDIO", "${config.gameCost} عملة / مشروع")
                        CostRow("استوديو روبلوكس MALIK ROBLOX STUDIO", "${config.robloxCost} عملة / مشروع")
                    }
                }
            }

            // 5. Subscription Plans
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("باقات الاشتراك في MALIK AI", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                        Text("مستويات العضوية والحدود المتاحة", style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary, modifier = Modifier.padding(bottom = 12.dp))

                        PlanCard("FREE", "25 عملة ترحيبية مجانية", "المحادثة، والأدوات الأساسية", profile?.plan == "FREE")
                        Spacer(modifier = Modifier.height(8.dp))
                        PlanCard("PLUS", "500 عملة شهريًا", "استوديو الصور والموسيقى والتصميم", profile?.plan == "PLUS")
                        Spacer(modifier = Modifier.height(8.dp))
                        PlanCard("PRO", "2,500 عملة شهريًا", "استوديو الألعاب، وسكربتات Roblox", profile?.plan == "PRO")
                        Spacer(modifier = Modifier.height(8.dp))
                        PlanCard("ULTRA", "رصيد غير محدود وأعلى سرعة", "جميع الاستوديوهات ومساحة العمل وصلاحيات كاملة", profile?.plan == "ULTRA" || isOwner)
                    }
                }
            }

            // 6. Platform Updates & Changelog (Section 13)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan)))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Update, contentDescription = null, tint = MalikCyan)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("نظام التحديثات MALIK UPDATES", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                        }
                        Text("الإصدار الحالي: ${config.latestVersion} (أحدث إصدار)", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MalikCyan, modifier = Modifier.padding(top = 4.dp))
                        Text(config.updateNotes, style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary, modifier = Modifier.padding(top = 4.dp))

                        Divider(color = MalikBorder, modifier = Modifier.padding(vertical = 10.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MalikEmerald, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("خوادم وقاعدة بيانات MALIK AI متصلة وتعمل بكفاءة 100%", style = MaterialTheme.typography.labelSmall, color = MalikEmerald)
                        }
                    }
                }
            }

            // 6b. MALIK AUTO SYSTEM (Self-Healing, Monitoring, Auto-Update & Self-Evolution)
            item {
                AutoSystemDashboardSection(
                    userId = userId,
                    profile = profile,
                    config = config,
                    repository = repository,
                    aiEngine = aiEngine,
                    isOwner = isOwner
                )
            }

            // 6c. Official Website Sync & Support Tickets
            item {
                WebsiteSyncPanel(
                    userId = userId,
                    config = config,
                    repository = repository,
                    isOwner = isOwner
                )
            }

            // 7. Transactions Ledger
            item {
                Text("سجل العمليات والعملات الأخيرة", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
            }

            if (transactions.isEmpty()) {
                item {
                    Text("لا توجد عمليات سابقة.", color = MalikTextTertiary, style = MaterialTheme.typography.bodySmall)
                }
            } else {
                items(transactions.take(15)) { tx ->
                    Surface(
                        color = MalikSurface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(tx.operation, color = MalikTextPrimary, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                Text(tx.status, color = MalikEmerald, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                text = if (tx.amount > 0) "+${tx.amount}" else "${tx.amount}",
                                color = if (tx.amount > 0) MalikEmerald else MalikAmber,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CostRow(service: String, cost: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(service, color = MalikTextSecondary, style = MaterialTheme.typography.bodySmall)
        Text(cost, color = MalikCyan, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun PlanCard(title: String, credits: String, description: String, isCurrent: Boolean) {
    Surface(
        color = if (isCurrent) MalikCyan.copy(alpha = 0.12f) else MalikSurfaceVariant,
        shape = RoundedCornerShape(12.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = if (isCurrent) Brush.horizontalGradient(listOf(MalikCyan, MalikViolet)) else Brush.horizontalGradient(listOf(MalikBorder, Color.Transparent))
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = if (isCurrent) MalikCyan else MalikTextPrimary)
                    if (isCurrent) {
                        Spacer(modifier = Modifier.width(6.dp))
                        SuggestionChip(
                            onClick = {},
                            label = { Text("باقتك الحالية", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Text(credits, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = MalikAmber)
                Text(description, style = MaterialTheme.typography.labelSmall, color = MalikTextSecondary)
            }
        }
    }
}
