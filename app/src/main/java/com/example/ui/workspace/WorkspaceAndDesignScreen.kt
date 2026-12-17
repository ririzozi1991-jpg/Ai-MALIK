package com.example.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceAndDesignScreen(
    userId: String,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    onOpenNavDrawer: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Design Studio, 1: Projects Workspace
    val profile by repository.observeProfile(userId).collectAsState(initial = null)
    val projects by repository.observeProjects(userId).collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (selectedTab == 0) Icons.Default.Brush else Icons.Default.FolderSpecial,
                            contentDescription = null,
                            tint = MalikCyan
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (selectedTab == 0) "استوديو التصميم MALIK DESIGN" else "مساحة العمل AI WORKSPACE",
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
                    text = { Text("التصميم (Design)") },
                    icon = { Icon(Icons.Default.Brush, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("المشاريع (${projects.size})") },
                    icon = { Icon(Icons.Default.Work, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (selectedTab == 0) {
                    DesignStudioTab(userId, profile, repository, aiEngine)
                } else {
                    WorkspaceProjectsTab(userId, projects, repository, aiEngine)
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 1. DESIGN STUDIO TAB
// -------------------------------------------------------------------------------------------------
@Composable
private fun DesignStudioTab(
    userId: String,
    profile: UserProfile?,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var prompt by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("واجهات تطبيقات (Mobile UI/UX)") }
    var isGenerating by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var projectSavedNotice by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val designTypes = listOf(
        "واجهات تطبيقات (Mobile UI/UX)",
        "تصميم شعارات وهوية بصرية (Logo & Brand)",
        "تصميم أغلفة وصور مصغرة (Thumbnails & Covers)",
        "واجهات مواقع إلكترونية (Web Landing Page)",
        "ملصقات وبوسترات إعلانية (Poster & Ads)"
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
                    Text("MALIK DESIGN — استوديو التصميم والهوية البصرية", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    Text(
                        text = "تصميم وتوليد واجهات المستخدم الحديثة، الشعارات، أكواد Jetpack Compose، ومفاهيم الهوية الرقمية.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MalikTextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("صف فكرة أو متطلبات التصميم...") },
                        placeholder = { Text("مثال: تطبيق توصيل ذكي بواجهة ليلية نيون فخمة ونظام تتبع حي وأزرار تفاعلية") },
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

                    Text("نوع التصميم المطلوب:", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(designTypes) { dt ->
                            FilterChip(
                                selected = selectedType == dt,
                                onClick = { selectedType = dt },
                                label = { Text(dt) }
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
                            if (!isOwner && credits < 5L) {
                                errorMessage = "رصيدك غير كافٍ. التكلفة: 5 عملات."
                                return@Button
                            }
                            isGenerating = true
                            errorMessage = null
                            projectSavedNotice = false
                            scope.launch {
                                val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.DESIGN_STUDIO, "DesignStudioGen")
                                val started = System.currentTimeMillis()
                                try {
                                    val generated = aiEngine.generateDesignProject(prompt, selectedType)
                                    resultText = generated
                                    repository.deductCreditsIfAllowed(userId, 5L, "design_studio")
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.DESIGN_STUDIO, System.currentTimeMillis() - started, true)
                                } catch (e: Exception) {
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.DESIGN_STUDIO, System.currentTimeMillis() - started, false, e.message)
                                    errorMessage = e.localizedMessage ?: "حدث خطأ أثناء التصميم"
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
                            Text("جاري ابتكار التصميم والأكواد...")
                        } else {
                            Icon(Icons.Default.Brush, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("إنشاء التصميم (5 عملات)")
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
                            Text("مخرجات التصميم والأكواد", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikCyan)
                            Row {
                                IconButton(onClick = { clipboardManager.setText(AnnotatedString(resultText ?: "")) }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "نسخ", tint = MalikTextSecondary)
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val project = WorkspaceProject(
                                                userId = userId,
                                                name = prompt.take(30).ifBlank { "مشروع تصميم جديد" },
                                                description = prompt,
                                                category = "DESIGN",
                                                filesCount = 2L,
                                                projectContent = resultText ?: ""
                                            )
                                            repository.saveProject(userId, project)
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
                                "✓ تم حفظ مشروع التصميم في مساحة العمل بنجاح!",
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
// 2. WORKSPACE PROJECTS TAB
// -------------------------------------------------------------------------------------------------
@Composable
private fun WorkspaceProjectsTab(
    userId: String,
    projects: List<WorkspaceProject>,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var newProjectDesc by remember { mutableStateOf("") }
    var newProjectCategory by remember { mutableStateOf("GENERAL") }
    var isPlanningProject by remember { mutableStateOf(false) }
    var selectedProjectForView by remember { mutableStateOf<WorkspaceProject?>(null) }
    var projectToDelete by remember { mutableStateOf<WorkspaceProject?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("مشاريعك المحفوظة", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    Text("إدارة المشروعات، الأكواد، والخطط التنفيذية", style = MaterialTheme.typography.bodySmall, color = MalikTextSecondary)
                }
                Button(
                    onClick = { showCreateDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("مشروع جديد")
                }
            }
        }

        if (projects.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MalikTextTertiary, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("لا توجد مشاريع حتى الآن", style = MaterialTheme.typography.titleMedium, color = MalikTextPrimary)
                        Text(
                            "ابدأ مشروعك الجديد ليقوم MALIK AI بتحليل المتطلبات وهيكلة الملفات.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MalikTextSecondary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        } else {
            items(projects) { project ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MalikSurface),
                    shape = RoundedCornerShape(14.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan.copy(alpha = 0.2f)))),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedProjectForView = project }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MalikSurfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (project.category) {
                                    "GAME" -> Icons.Default.SportsEsports
                                    "ROBLOX" -> Icons.Default.ViewInAr
                                    "DESIGN" -> Icons.Default.Brush
                                    "MUSIC" -> Icons.Default.MusicNote
                                    "VIDEO" -> Icons.Default.Videocam
                                    else -> Icons.Default.Code
                                },
                                contentDescription = null,
                                tint = MalikCyan
                            )
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(project.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                            Text(
                                text = project.description.take(80) + if (project.description.length > 80) "..." else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MalikTextSecondary,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Row(modifier = Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SuggestionChip(
                                    onClick = {},
                                    label = { Text(project.category, style = MaterialTheme.typography.labelSmall) }
                                )
                                SuggestionChip(
                                    onClick = {},
                                    label = { Text("${project.filesCount} ملفات", style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }

                        IconButton(onClick = { projectToDelete = project }) {
                            Icon(Icons.Default.Delete, contentDescription = "حذف المشروع", tint = MalikRed.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }
    }

    // Project Details Modal Dialog
    if (selectedProjectForView != null) {
        val proj = selectedProjectForView!!
        AlertDialog(
            onDismissRequest = { selectedProjectForView = null },
            title = {
                Text(proj.name, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MalikCyan)
            },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                    item {
                        Text("الوصف والتصنيف:", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextSecondary)
                        Text(proj.description, style = MaterialTheme.typography.bodyMedium, color = MalikTextPrimary, modifier = Modifier.padding(bottom = 12.dp))

                        Text("محتوى وهيكل ملفات المشروع:", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextSecondary)
                        Surface(
                            color = Color(0xFF090D14),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        ) {
                            Text(
                                text = proj.projectContent.ifBlank { "لا يوجد محتوى ملفات مسجل بعد." },
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFE2E8F0),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(proj.projectContent))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B))
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("نسخ كود المشروع")
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedProjectForView = null }) {
                    Text("إغلاق", color = MalikTextSecondary)
                }
            },
            containerColor = MalikSurface
        )
    }

    // Create Project Dialog
    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { if (!isPlanningProject) showCreateDialog = false },
            title = { Text("إنشاء مشروع جديد في MALIK WORKSPACE", color = MalikTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newProjectName,
                        onValueChange = { newProjectName = it },
                        label = { Text("اسم المشروع") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newProjectDesc,
                        onValueChange = { newProjectDesc = it },
                        label = { Text("وصف المشروع والمتطلبات") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp)
                    )
                    Text("فئة المشروع:", style = MaterialTheme.typography.labelSmall, color = MalikTextSecondary)
                    val cats = listOf("GENERAL", "GAME", "ROBLOX", "DESIGN", "MUSIC")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(cats) { cat ->
                            FilterChip(
                                selected = newProjectCategory == cat,
                                onClick = { newProjectCategory = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newProjectName.isBlank()) return@Button
                        isPlanningProject = true
                        scope.launch {
                            try {
                                val plan = aiEngine.generateWorkspaceProjectPlan(newProjectName, newProjectDesc, newProjectCategory)
                                val project = WorkspaceProject(
                                    userId = userId,
                                    name = newProjectName,
                                    description = newProjectDesc,
                                    category = newProjectCategory,
                                    filesCount = 5L,
                                    projectContent = plan
                                )
                                repository.saveProject(userId, project)
                                showCreateDialog = false
                                newProjectName = ""
                                newProjectDesc = ""
                            } catch (_: Exception) {
                            } finally {
                                isPlanningProject = false
                            }
                        }
                    },
                    enabled = newProjectName.isNotBlank() && !isPlanningProject,
                    colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B))
                ) {
                    if (isPlanningProject) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color(0xFF00222B))
                    } else {
                        Text("تحليل وإنشاء")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("إلغاء", color = MalikTextSecondary)
                }
            },
            containerColor = MalikSurface
        )
    }

    // Delete confirmation dialog
    if (projectToDelete != null) {
        val proj = projectToDelete!!
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text("تأكيد حذف المشروع", color = MalikRed) },
            text = { Text("هل أنت متأكد من رغبتك في حذف المشروع '${proj.name}' نهائيًا؟ هذا الإجراء لا يمكن التراجع عنه.", color = MalikTextPrimary) },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.deleteProject(userId, proj.id)
                            projectToDelete = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MalikRed)
                ) {
                    Text("نعم، حذف المشروع")
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) {
                    Text("إلغاء", color = MalikTextSecondary)
                }
            },
            containerColor = MalikSurface
        )
    }
}
