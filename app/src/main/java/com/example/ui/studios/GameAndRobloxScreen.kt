package com.example.ui.studios

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.autosystem.AutoSystemMonitor
import com.example.autosystem.SystemSubsystem
import com.example.data.ai.MalikAiEngine
import com.example.data.model.UserProfile
import com.example.data.model.WorkspaceProject
import com.example.data.repository.FirestoreRepository
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameAndRobloxScreen(
    userId: String,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    onOpenNavDrawer: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Game Studio, 1: Roblox Studio, 2: Playable Mini-Game
    val profile by repository.observeProfile(userId).collectAsState(initial = null)
    val config by repository.observeConfig().collectAsState(initial = com.example.data.model.PlatformConfig())

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when (selectedTab) {
                                0 -> Icons.Default.SportsEsports
                                1 -> Icons.Default.ViewInAr
                                else -> Icons.Default.PlayCircle
                            },
                            contentDescription = null,
                            tint = MalikCyan
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = when (selectedTab) {
                                0 -> "استوديو الألعاب"
                                1 -> "استوديو Roblox"
                                else -> "منطقة اللعب والاختبار"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MalikTextPrimary
                        )
                    }
                },
                actions = {
                    Surface(
                        color = MalikSurfaceVariant,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, tint = MalikAmber, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (profile?.role == "owner") "∞ عملة" else "${profile?.credits ?: 0} عملة",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MalikTextPrimary
                            )
                        }
                    }
                    IconButton(onClick = onOpenNavDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "القائمة", tint = MalikTextSecondary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MalikDarkBg)
            )
        },
        containerColor = MalikDarkBg
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MalikSurface,
                contentColor = MalikCyan,
                divider = {}
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("ألعاب (Games)") },
                    icon = { Icon(Icons.Default.SportsEsports, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("روبلوكس (Roblox)") },
                    icon = { Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("تجربة لعب (Play)") },
                    icon = { Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> GameStudioTab(userId, profile, repository, aiEngine, config.gameCost)
                    1 -> RobloxStudioTab(userId, profile, repository, aiEngine, config.robloxCost)
                    2 -> PlayableMiniGameTab()
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 1. GAME STUDIO TAB
// -------------------------------------------------------------------------------------------------
@Composable
private fun GameStudioTab(
    userId: String,
    profile: UserProfile?,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    cost: Long
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var prompt by remember { mutableStateOf("") }
    var selectedGenre by remember { mutableStateOf("لعبة بقاء في عالم مفتوح (Open-World Survival)") }
    var isGenerating by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var isSavingProject by remember { mutableStateOf(false) }
    var projectSavedNotice by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val genres = listOf(
        "لعبة بقاء في عالم مفتوح (Open-World Survival)",
        "لعبة مغامرات ثنائية الأبعاد (2D Metroidvania)",
        "لعبة قتال أكشن ثلاثية الأبعاد (3D Action/Combat)",
        "لعبة رعب نفسي (Psychological Horror)",
        "لعبة ألغاز إستراتيجية (Strategy Puzzle)"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MalikSurface),
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan.copy(alpha = 0.5f))))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Gamepad, contentDescription = null, tint = MalikCyan)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("MALIK GAME STUDIO", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    }
                    Text(
                        text = "تصميم ألعاب كاملة: وثيقة التصميم (GDD)، الأعداء، المراحل، ونظام الأكواد البرمجية القابلة للتشغيل والتصدير.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MalikTextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("صف فكرة اللعبة التي تريد بناءها...") },
                        placeholder = { Text("مثال: لعبة نجاة في جزيرة غامضة فيها موارد وكائنات ليلية ونظام بناء حصون وتطوير أسلحة") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MalikCyan,
                            unfocusedBorderColor = MalikBorder,
                            focusedTextColor = MalikTextPrimary,
                            unfocusedTextColor = MalikTextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text("قالب وتصنيف اللعبة (Genre):", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(genres) { g ->
                            FilterChip(
                                selected = selectedGenre == g,
                                onClick = { selectedGenre = g },
                                label = { Text(g) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (errorMessage != null) {
                        Text(errorMessage ?: "", color = MalikRed, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                    }

                    Button(
                        onClick = {
                            if (prompt.isBlank()) return@Button
                            val isOwner = repository.isCurrentUserOwner()
                            val credits = profile?.credits ?: 0L
                            if (!isOwner && credits < cost) {
                                errorMessage = "رصيدك غير كافٍ. التكلفة: $cost عملات."
                                return@Button
                            }
                            isGenerating = true
                            errorMessage = null
                            projectSavedNotice = false
                            scope.launch {
                                val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.GAME_STUDIO, "GameProjectGen")
                                val started = System.currentTimeMillis()
                                try {
                                    val generated = aiEngine.generateGameStudioProject(prompt, selectedGenre)
                                    resultText = generated
                                    AutoSystemMonitor.inspectCodeSnippetForErrors(generated, "kotlin", SystemSubsystem.GAME_STUDIO)
                                    repository.deductCreditsIfAllowed(userId, cost, "game_studio")
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.GAME_STUDIO, System.currentTimeMillis() - started, true)
                                } catch (e: Exception) {
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.GAME_STUDIO, System.currentTimeMillis() - started, false, e.message)
                                    errorMessage = e.localizedMessage ?: "حدث خطأ أثناء بناء اللعبة"
                                } finally {
                                    isGenerating = false
                                }
                            }
                        },
                        enabled = prompt.isNotBlank() && !isGenerating,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color(0xFF00222B), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("جاري بناء مشروع اللعبة والأكواد...")
                        } else {
                            Icon(Icons.Default.SportsEsports, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("إنشاء مشروع اللعبة ($cost عملة)")
                        }
                    }
                }
            }
        }

        if (resultText != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikCyan, MalikViolet)))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("مشروع وتصميم اللعبة", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikCyan)
                            Row {
                                IconButton(onClick = { clipboardManager.setText(AnnotatedString(resultText ?: "")) }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "نسخ المشروع", tint = MalikTextSecondary)
                                }
                                IconButton(
                                    onClick = {
                                        isSavingProject = true
                                        scope.launch {
                                            val project = WorkspaceProject(
                                                userId = userId,
                                                name = prompt.take(30).ifBlank { "مشروع لعبة جديد" },
                                                description = prompt,
                                                category = "GAME",
                                                filesCount = 4L,
                                                projectContent = resultText ?: ""
                                            )
                                            repository.saveProject(userId, project)
                                            isSavingProject = false
                                            projectSavedNotice = true
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = "حفظ في مساحة العمل", tint = MalikEmerald)
                                }
                            }
                        }

                        if (projectSavedNotice) {
                            Text(
                                "✓ تم حفظ المشروع في مساحة العمل الخاصة بك!",
                                color = MalikEmerald,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        Text(
                            text = resultText ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MalikTextPrimary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 2. ROBLOX STUDIO TAB
// -------------------------------------------------------------------------------------------------
@Composable
private fun RobloxStudioTab(
    userId: String,
    profile: UserProfile?,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    cost: Long
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var prompt by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var isSavingProject by remember { mutableStateOf(false) }
    var projectSavedNotice by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MalikSurface),
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikVioletBright.copy(alpha = 0.5f))))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ViewInAr, contentDescription = null, tint = MalikVioletBright)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("MALIK ROBLOX STUDIO", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    }
                    Text(
                        text = "تصميم خرائط وسكربتات Roblox احترافية بلغة Luau: أنظمة القتال، المتاجر، الليدربورد، والمهام مع تعليمات الاستيراد إلى Roblox Studio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MalikTextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("صف خريطة أو نظام Roblox الذي تريده...") },
                        placeholder = { Text("مثال: خريطة عالم مفتوح فيها قرية وغابة وقلعة وأعداء ومتاجر ونظام عملات وليدربورد") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MalikVioletBright,
                            unfocusedBorderColor = MalikBorder,
                            focusedTextColor = MalikTextPrimary,
                            unfocusedTextColor = MalikTextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    if (errorMessage != null) {
                        Text(errorMessage ?: "", color = MalikRed, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                    }

                    Button(
                        onClick = {
                            if (prompt.isBlank()) return@Button
                            val isOwner = repository.isCurrentUserOwner()
                            val credits = profile?.credits ?: 0L
                            if (!isOwner && credits < cost) {
                                errorMessage = "رصيدك غير كافٍ. التكلفة: $cost عملات."
                                return@Button
                            }
                            isGenerating = true
                            errorMessage = null
                            projectSavedNotice = false
                            scope.launch {
                                val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.ROBLOX_STUDIO, "RobloxScriptGen")
                                val started = System.currentTimeMillis()
                                try {
                                    val generated = aiEngine.generateRobloxStudioProject(prompt)
                                    resultText = generated
                                    repository.deductCreditsIfAllowed(userId, cost, "roblox_studio")
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.ROBLOX_STUDIO, System.currentTimeMillis() - started, true)
                                } catch (e: Exception) {
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.ROBLOX_STUDIO, System.currentTimeMillis() - started, false, e.message)
                                    errorMessage = e.localizedMessage ?: "حدث خطأ أثناء بناء مشروع Roblox"
                                } finally {
                                    isGenerating = false
                                }
                            }
                        },
                        enabled = prompt.isNotBlank() && !isGenerating,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MalikVioletBright, contentColor = Color(0xFF1A0033)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color(0xFF1A0033), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("جاري برمجة سكربتات Luau وتخطيط الخريطة...")
                        } else {
                            Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("إنشاء مشروع Roblox ($cost عملة)")
                        }
                    }
                }
            }
        }

        if (resultText != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikVioletBright, MalikCyan)))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("مشروع وسكربتات Luau", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikVioletBright)
                            Row {
                                IconButton(onClick = { clipboardManager.setText(AnnotatedString(resultText ?: "")) }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "نسخ السكربتات", tint = MalikTextSecondary)
                                }
                                IconButton(
                                    onClick = {
                                        isSavingProject = true
                                        scope.launch {
                                            val project = WorkspaceProject(
                                                userId = userId,
                                                name = prompt.take(30).ifBlank { "مشروع روبلوكس جديد" },
                                                description = prompt,
                                                category = "ROBLOX",
                                                filesCount = 3L,
                                                projectContent = resultText ?: ""
                                            )
                                            repository.saveProject(userId, project)
                                            isSavingProject = false
                                            projectSavedNotice = true
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Save, contentDescription = "حفظ في مساحة العمل", tint = MalikEmerald)
                                }
                            }
                        }

                        if (projectSavedNotice) {
                            Text(
                                "✓ تم حفظ مشروع Roblox في مساحة العمل الخاصة بك!",
                                color = MalikEmerald,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        Text(
                            text = resultText ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MalikTextPrimary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 3. PLAYABLE MINI-GAME TAB (Cyber Runner Interactive Canvas)
// -------------------------------------------------------------------------------------------------
@Composable
private fun PlayableMiniGameTab() {
    var playerY by remember { mutableFloatStateOf(150f) }
    var score by remember { mutableIntStateOf(0) }
    var isRunning by remember { mutableStateOf(false) }
    var isGameOver by remember { mutableStateOf(false) }
    var obstacleX by remember { mutableFloatStateOf(600f) }

    // Game loop
    LaunchedEffect(isRunning) {
        while (isRunning) {
            delay(25L)
            obstacleX -= 12f
            if (obstacleX < -40f) {
                obstacleX = 700f
                score += 10
            }

            // Simple collision check
            if (obstacleX in 60f..140f && playerY > 120f) {
                isGameOver = true
                isRunning = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MalikSurface),
            shape = RoundedCornerShape(16.dp),
            border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan)))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("MALIK CYBER RUNNER — بيئة الاختبار الحية", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikCyan)
                    Text("النقاط: $score", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikAmber)
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Canvas Game Arena
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF070B14))
                        .border(1.dp, MalikCyan.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                        .clickable {
                            if (!isRunning && !isGameOver) {
                                isRunning = true
                            } else if (isRunning) {
                                // Jump!
                                playerY = 60f
                            } else if (isGameOver) {
                                score = 0
                                obstacleX = 600f
                                playerY = 150f
                                isGameOver = false
                                isRunning = true
                            }
                        }
                ) {
                    // Gravity recovery
                    LaunchedEffect(playerY) {
                        if (playerY < 150f) {
                            delay(260L)
                            playerY = 150f
                        }
                    }

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val groundY = size.height - 30f
                        // Ground Line
                        drawLine(
                            color = MalikCyan,
                            start = Offset(0f, groundY),
                            end = Offset(size.width, groundY),
                            strokeWidth = 3f
                        )

                        // Player (Cyber Drone / Runner)
                        drawCircle(
                            color = MalikCyan,
                            radius = 20f,
                            center = Offset(100f, playerY)
                        )

                        // Obstacle
                        drawRect(
                            color = MalikRed,
                            topLeft = Offset(obstacleX, groundY - 45f),
                            size = Size(26f, 45f)
                        )
                    }

                    if (!isRunning && !isGameOver) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("اضغط هنا للبدء والقفز!", style = MaterialTheme.typography.titleMedium, color = MalikCyan)
                        }
                    }

                    if (isGameOver) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("انتهت الجولة!", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MalikRed)
                                Text("اضغط لإعادة المحاولة", style = MaterialTheme.typography.bodyMedium, color = MalikTextPrimary)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            if (isRunning) {
                                playerY = 60f // jump
                            } else {
                                score = 0
                                obstacleX = 600f
                                playerY = 150f
                                isGameOver = false
                                isRunning = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isRunning) "قفز (JUMP)" else "بدء اللعب")
                    }

                    Text("محرك الاختبار التفاعلي 2D", color = MalikTextTertiary, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
