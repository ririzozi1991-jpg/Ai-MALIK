package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.example.autosystem.AutoSystemMonitor
import com.example.autosystem.ErrorCategory
import com.example.autosystem.ErrorSeverity
import com.example.autosystem.MalikAutoCoordinator
import com.example.autosystem.OverallHealthStatus
import com.example.autosystem.SystemSubsystem
import com.example.data.ai.MalikAiEngine
import com.example.data.model.PlatformConfig
import com.example.data.repository.FirestoreRepository
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutUser
import com.example.ui.chat.ChatScreen
import com.example.ui.chat.ChatViewModel
import com.example.ui.owner.OwnerControlCenterScreen
import com.example.ui.studios.GameAndRobloxScreen
import com.example.ui.studios.MediaStudiosScreen
import com.example.ui.theme.*
import com.example.ui.workspace.WorkspaceAndDesignScreen
import com.example.util.configureAppCheck
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Install non-destructive global exception monitor for MALIK AUTO SYSTEM
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                AutoSystemMonitor.reportError(
                    subsystem = SystemSubsystem.FRONTEND_UI,
                    category = ErrorCategory.KOTLIN_ANDROID,
                    severity = ErrorSeverity.CRITICAL,
                    title = "استثناء غير معالج في ${thread.name}",
                    rawMessage = throwable.message ?: throwable::class.java.simpleName,
                    affectedModule = throwable.stackTrace.firstOrNull()?.className ?: "MainActivity"
                )
            } catch (_: Throwable) {
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }

        // STEP 1: Mandatory App Check configuration with launch intent before setContent or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            MalikAiTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavigation()
                }
            }
        }
    }
}

enum class MalikScreen(val title: String, val icon: ImageVector) {
    CHAT("العقل المركزي", Icons.Default.Psychology),
    MEDIA_STUDIOS("استوديوهات الوسائط", Icons.Default.Palette),
    GAME_STUDIOS("الألعاب وRoblox", Icons.Default.SportsEsports),
    WORKSPACE("التصميم ومساحة العمل", Icons.Default.Work),
    OWNER_CENTER("لوحة المالك والعملات", Icons.Default.AdminPanelSettings)
}

@Composable
fun AppNavigation() {
    val context = LocalContext.current
    val hasFirebase = remember { FirebaseApp.getApps(context).isNotEmpty() }
    var currentUser by remember {
        mutableStateOf(if (hasFirebase) Firebase.auth.currentUser else null)
    }
    var isGuestMode by remember { mutableStateOf(!hasFirebase) }

    DisposableEffect(hasFirebase) {
        if (!hasFirebase) {
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                currentUser = auth.currentUser
            }
            Firebase.auth.addAuthStateListener(listener)
            onDispose {
                Firebase.auth.removeAuthStateListener(listener)
            }
        }
    }

    if (currentUser == null && !isGuestMode) {
        AuthScreen(
            onAuthSuccess = {
                currentUser = if (hasFirebase) Firebase.auth.currentUser else null
            },
            onContinueAsGuest = {
                isGuestMode = true
            }
        )
    } else {
        val uid = currentUser?.uid ?: "guest_user"
        val email = currentUser?.email ?: "guest@malik.ai"
        val name = currentUser?.displayName ?: "زائر MALIK AI"
        key(uid) {
            MainPlatformShell(
                userId = uid,
                userEmail = email,
                userName = name,
                isGuest = isGuestMode,
                onExitGuestMode = { isGuestMode = false }
            )
        }
    }
}

@Composable
fun MainPlatformShell(
    userId: String,
    userEmail: String,
    userName: String,
    isGuest: Boolean = false,
    onExitGuestMode: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(userId) { FirestoreRepository(context) }
    val aiEngine = remember { MalikAiEngine() }
    val chatViewModel = remember(userId) { ChatViewModel(userId, repository, aiEngine) }
    val credentialManager = remember { CredentialManager.create(context) }

    // Initialize user profile in Firestore if first login
    LaunchedEffect(userId) {
        repository.getOrCreateProfile(userId, userEmail, userName)
    }

    val userProfile by repository.observeProfile(userId).collectAsState(initial = null)
    val config by repository.observeConfig().collectAsState(initial = PlatformConfig())
    val conversations by repository.observeConversations(userId).collectAsState(initial = emptyList())
    val projects by repository.observeProjects(userId).collectAsState(initial = emptyList())
    val healthReport by AutoSystemMonitor.latestHealthReport.collectAsState()

    // Continuous autonomous monitoring & self-healing loop (MALIK AUTO SYSTEM)
    LaunchedEffect(userId) {
        while (isActive) {
            try {
                MalikAutoCoordinator.runFullDiagnosticAndRepairCycle(
                    userId = userId,
                    repository = repository,
                    aiEngine = aiEngine,
                    config = config,
                    conversationsCount = conversations.size,
                    projectsCount = projects.size,
                    ownerCredits = userProfile?.credits ?: 0L
                )
            } catch (_: Exception) {
            }
            delay(45_000L)
        }
    }

    var currentScreen by remember { mutableStateOf(MalikScreen.CHAT) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    // Handle back button on secondary screens to return to chat
    if (currentScreen != MalikScreen.CHAT) {
        BackHandler {
            currentScreen = MalikScreen.CHAT
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MalikSurface,
                drawerContentColor = MalikTextPrimary,
                modifier = Modifier.width(320.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    // Drawer Header
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MalikSurfaceVariant)
                                .border(1.5.dp, MalikCyan, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Psychology, contentDescription = null, tint = MalikCyan, modifier = Modifier.size(28.dp))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                "MALIK AI",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.5.sp
                                ),
                                color = MalikTextPrimary
                            )
                            Text(
                                "المنصة المستقلة المتكاملة",
                                style = MaterialTheme.typography.labelSmall,
                                color = MalikCyan
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // User Info Card in Drawer
                    Surface(
                        color = MalikSurfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = userProfile?.displayName?.ifBlank { "مستخدم MALIK AI" } ?: userName.ifBlank { "مستخدم" },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = MalikTextPrimary
                            )
                            Text(
                                text = userEmail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MalikTextTertiary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Bolt, contentDescription = null, tint = MalikAmber, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (userProfile?.role == "owner") "∞ عملة (مالك المنصة)" else "${userProfile?.credits ?: 0} عملة",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MalikAmber
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            val statusColor = when (healthReport.overallStatus) {
                                OverallHealthStatus.HEALTHY -> MalikEmerald
                                OverallHealthStatus.RECOVERING -> MalikCyan
                                OverallHealthStatus.DEGRADED -> MalikAmber
                                OverallHealthStatus.CRITICAL -> MalikRed
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.HealthAndSafety, contentDescription = null, tint = statusColor, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "AUTO SYSTEM: ${healthReport.healthScore}% • ${healthReport.overallStatus.labelAr}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MalikBorder)

                Spacer(modifier = Modifier.height(8.dp))

                // Navigation Items
                MalikScreen.values().forEach { screen ->
                    val isSelected = currentScreen == screen
                    NavigationDrawerItem(
                        icon = {
                            Icon(
                                screen.icon,
                                contentDescription = null,
                                tint = if (isSelected) MalikCyan else MalikTextSecondary
                            )
                        },
                        label = {
                            Text(
                                text = screen.title,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                        },
                        selected = isSelected,
                        onClick = {
                            currentScreen = screen
                            scope.launch { drawerState.close() }
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = MalikCyan.copy(alpha = 0.15f),
                            selectedTextColor = MalikCyan,
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = MalikTextPrimary
                        ),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                HorizontalDivider(color = MalikBorder)

                // Sign Out or Exit Guest Mode
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Logout, contentDescription = null, tint = MalikRed) },
                    label = { Text(if (isGuest) "العودة لشاشة الدخول" else "تسجيل الخروج", color = MalikRed) },
                    selected = false,
                    onClick = {
                        scope.launch {
                            drawerState.close()
                            if (isGuest) {
                                onExitGuestMode()
                            } else {
                                signOutUser(credentialManager, scope)
                            }
                        }
                    },
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    ) {
        when (currentScreen) {
            MalikScreen.CHAT -> {
                ChatScreen(
                    viewModel = chatViewModel,
                    onOpenNavDrawer = { scope.launch { drawerState.open() } }
                )
            }
            MalikScreen.MEDIA_STUDIOS -> {
                MediaStudiosScreen(
                    userId = userId,
                    repository = repository,
                    aiEngine = aiEngine,
                    onOpenNavDrawer = { scope.launch { drawerState.open() } }
                )
            }
            MalikScreen.GAME_STUDIOS -> {
                GameAndRobloxScreen(
                    userId = userId,
                    repository = repository,
                    aiEngine = aiEngine,
                    onOpenNavDrawer = { scope.launch { drawerState.open() } }
                )
            }
            MalikScreen.WORKSPACE -> {
                WorkspaceAndDesignScreen(
                    userId = userId,
                    repository = repository,
                    aiEngine = aiEngine,
                    onOpenNavDrawer = { scope.launch { drawerState.open() } }
                )
            }
            MalikScreen.OWNER_CENTER -> {
                OwnerControlCenterScreen(
                    userId = userId,
                    repository = repository,
                    aiEngine = aiEngine,
                    onOpenNavDrawer = { scope.launch { drawerState.open() } }
                )
            }
        }
    }
}
