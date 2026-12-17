package com.example.ui.studios

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.autosystem.AutoSystemMonitor
import com.example.autosystem.SystemSubsystem
import com.example.data.ai.MalikAiEngine
import com.example.data.model.UserProfile
import com.example.data.repository.FirestoreRepository
import com.example.ui.theme.*
import com.example.util.AudioSynthesizer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaStudiosScreen(
    userId: String,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    onOpenNavDrawer: () -> Unit
) {
    var selectedStudioTab by remember { mutableIntStateOf(0) } // 0: Images, 1: Video, 2: Music
    val profile by repository.observeProfile(userId).collectAsState(initial = null)
    val config by repository.observeConfig().collectAsState(initial = com.example.data.model.PlatformConfig())

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when (selectedStudioTab) {
                                0 -> Icons.Default.Palette
                                1 -> Icons.Default.Videocam
                                else -> Icons.Default.MusicNote
                            },
                            contentDescription = null,
                            tint = MalikCyan
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = when (selectedStudioTab) {
                                0 -> "استوديو الصور"
                                1 -> "استوديو الفيديو"
                                else -> "استوديو الموسيقى"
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
            // Tab Selector
            TabRow(
                selectedTabIndex = selectedStudioTab,
                containerColor = MalikSurface,
                contentColor = MalikCyan,
                divider = {}
            ) {
                Tab(
                    selected = selectedStudioTab == 0,
                    onClick = { selectedStudioTab = 0 },
                    text = { Text("الصور (Images)") },
                    icon = { Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedStudioTab == 1,
                    onClick = { selectedStudioTab = 1 },
                    text = { Text("الفيديو (Video)") },
                    icon = { Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedStudioTab == 2,
                    onClick = { selectedStudioTab = 2 },
                    text = { Text("الموسيقى (Music)") },
                    icon = { Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }

            // Content
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedStudioTab) {
                    0 -> ImageStudioContent(userId, profile, repository, aiEngine, config.imageCost)
                    1 -> VideoStudioContent(userId, profile, repository, aiEngine, config.videoCost)
                    2 -> MusicStudioContent(userId, profile, repository, aiEngine, config.musicCost)
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// 1. IMAGE STUDIO
// -------------------------------------------------------------------------------------------------
@Composable
private fun ImageStudioContent(
    userId: String,
    profile: UserProfile?,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    cost: Long
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var prompt by remember { mutableStateOf("") }
    var selectedStyle by remember { mutableStateOf("واقعي سينمائي (Photorealistic)") }
    var selectedRatio by remember { mutableStateOf("1:1 (Square)") }
    var isGenerating by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val styles = listOf("واقعي سينمائي (Photorealistic)", "أنمي / كرتوني (Anime)", "ثلاثي الأبعاد (3D Cyberpunk)", "رسم زيتي فني (Oil Painting)")
    val ratios = listOf("1:1 (Square)", "16:9 (Landscape)", "9:16 (Story/Reel)", "4:3 (Classic)")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MalikSurface),
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan.copy(alpha = 0.4f))))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MalikCyan)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("MALIK AI IMAGE STUDIO", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    }
                    Text(
                        text = "أنشئ تصاميم وصورًا فائقة الجمال بدقة عالية من خلال التوجيه الفني والذكاء الاصطناعي المركزي.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MalikTextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("صف الصورة التي تتخيلها...") },
                        placeholder = { Text("مثال: قصر عائم في سماء مستقبلية مضيئة بالنيون والغيوم الذهبية") },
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

                    Text("النمط الفني (Style):", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(styles) { style ->
                            FilterChip(
                                selected = selectedStyle == style,
                                onClick = { selectedStyle = style },
                                label = { Text(style, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MalikCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = MalikCyan
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text("نسبة الأبعاد (Aspect Ratio):", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(ratios) { ratio ->
                            FilterChip(
                                selected = selectedRatio == ratio,
                                onClick = { selectedRatio = ratio },
                                label = { Text(ratio, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MalikViolet.copy(alpha = 0.2f),
                                    selectedLabelColor = MalikVioletBright
                                )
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
                            scope.launch {
                                val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.IMAGE_STUDIO, "ImageGeneration")
                                val started = System.currentTimeMillis()
                                try {
                                    val generated = aiEngine.generateImageConcept(prompt, selectedStyle, selectedRatio)
                                    resultText = generated
                                    repository.deductCreditsIfAllowed(userId, cost, "image_studio")
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.IMAGE_STUDIO, System.currentTimeMillis() - started, true)
                                } catch (e: Exception) {
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.IMAGE_STUDIO, System.currentTimeMillis() - started, false, e.message)
                                    errorMessage = e.localizedMessage ?: "حدث خطأ أثناء الإنشاء"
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
                            Text("جاري الإنشاء والتحليل الفني...")
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("إنشاء الصورة ($cost عملة)")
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
                            Text("مخرجات العمل الفني", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikCyan)
                            IconButton(onClick = { clipboardManager.setText(AnnotatedString(resultText ?: "")) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "نسخ", tint = MalikTextSecondary)
                            }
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
// 2. VIDEO STUDIO
// -------------------------------------------------------------------------------------------------
@Composable
private fun VideoStudioContent(
    userId: String,
    profile: UserProfile?,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    cost: Long
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var prompt by remember { mutableStateOf("") }
    var selectedDuration by remember { mutableIntStateOf(8) }
    var selectedQuality by remember { mutableStateOf("1080p Full HD") }
    var selectedRatio by remember { mutableStateOf("16:9 Cinematic") }
    var isGenerating by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val durations = listOf(5, 8, 10, 15, 30)
    val qualities = listOf("720p HD", "1080p Full HD", "2K QHD", "4K Ultra HD")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MalikSurface),
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikVioletBright.copy(alpha = 0.4f))))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Movie, contentDescription = null, tint = MalikVioletBright)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("MALIK AI VIDEO STUDIO", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    }
                    Text(
                        text = "تصميم وإخراج مشاهد فيديو سينمائية بالذكاء الاصطناعي مع خطة المشاهد (Storyboard) وحركة الكاميرا.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MalikTextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("اكتب فكرة المشهد أو الفيديو...") },
                        placeholder = { Text("مثال: معركة ملحمية لطائرات درونز سريعة بين ناطحات سحاب في مدينة مستقبلية ممطرة") },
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

                    Text("المدة الزمنية (الثواني):", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        durations.forEach { dur ->
                            FilterChip(
                                selected = selectedDuration == dur,
                                onClick = { selectedDuration = dur },
                                label = { Text("$dur ثوانٍ") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MalikViolet.copy(alpha = 0.3f),
                                    selectedLabelColor = MalikVioletBright
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text("الجودة المستهدفة:", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(qualities) { q ->
                            FilterChip(
                                selected = selectedQuality == q,
                                onClick = { selectedQuality = q },
                                label = { Text(q) }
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
                            scope.launch {
                                val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.VIDEO_STUDIO, "VideoGeneration")
                                val started = System.currentTimeMillis()
                                try {
                                    val generated = aiEngine.generateVideoStoryboard(prompt, selectedDuration, selectedQuality, selectedRatio)
                                    resultText = generated
                                    repository.deductCreditsIfAllowed(userId, cost, "video_studio")
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.VIDEO_STUDIO, System.currentTimeMillis() - started, true)
                                } catch (e: Exception) {
                                    AutoSystemMonitor.completeTask(taskId, SystemSubsystem.VIDEO_STUDIO, System.currentTimeMillis() - started, false, e.message)
                                    errorMessage = e.localizedMessage ?: "حدث خطأ أثناء إخراج الفيديو"
                                } finally {
                                    isGenerating = false
                                }
                            }
                        },
                        enabled = prompt.isNotBlank() && !isGenerating,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MalikVioletBright, contentColor = Color(0xFF1B0033)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color(0xFF1B0033), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("جاري إخراج المشاهد السينمائية...")
                        } else {
                            Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("إخراج وتوليد الفيديو ($cost عملة)")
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
                            Text("المخطط السينمائي للمشاهد", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikVioletBright)
                            IconButton(onClick = { clipboardManager.setText(AnnotatedString(resultText ?: "")) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "نسخ", tint = MalikTextSecondary)
                            }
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
// 3. MUSIC STUDIO
// -------------------------------------------------------------------------------------------------
@Composable
private fun MusicStudioContent(
    userId: String,
    profile: UserProfile?,
    repository: FirestoreRepository,
    aiEngine: MalikAiEngine,
    cost: Long
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var prompt by remember { mutableStateOf("") }
    var selectedGenre by remember { mutableStateOf("سينمائي (Cinematic)") }
    var selectedMood by remember { mutableStateOf("حماسي وملحمي (Epic & Energetic)") }
    var isGenerating by remember { mutableStateOf(false) }
    var isPlayingTrack by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val genres = listOf("سينمائي (Cinematic)", "موسيقى ألعاب (Arcade / 8-bit)", "موسيقى هادئة (Ambient)", "موسيقى إلكترونية (Cyber Synth)")
    val moods = listOf("حماسي وملحمي (Epic & Energetic)", "هادئ ومريح (Peaceful)", "غامض ومثير (Mystery)", "مبهج وإيجابي (Upbeat)")

    DisposableEffect(Unit) {
        onDispose { AudioSynthesizer.stop() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MalikSurface),
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikAmber.copy(alpha = 0.4f))))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Headphones, contentDescription = null, tint = MalikAmber)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("MALIK MUSIC — استوديو الموسيقى والأصوات", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    }
                    Text(
                        text = "تأليف موسيقي أصلي، كتابة كلمات، وتوليد نغمات ومؤثرات صوتية حقيقية قابلة للاستماع.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MalikTextSecondary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("صف المقطوعة أو الأغنية...") },
                        placeholder = { Text("مثال: موسيقى بداية لعبة مغامرات ملحمية في قلعة غامضة مع إيقاع تصاعدي") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MalikAmber,
                            unfocusedBorderColor = MalikBorder,
                            focusedTextColor = MalikTextPrimary,
                            unfocusedTextColor = MalikTextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text("النوع الموسيقي (Genre):", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(genres) { g ->
                            FilterChip(
                                selected = selectedGenre == g,
                                onClick = { selectedGenre = g },
                                label = { Text(g) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text("المزاج / الإحساس (Mood):", style = MaterialTheme.typography.labelMedium, color = MalikTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        items(moods) { m ->
                            FilterChip(
                                selected = selectedMood == m,
                                onClick = { selectedMood = m },
                                label = { Text(m) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    if (errorMessage != null) {
                        Text(errorMessage ?: "", color = MalikRed, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                scope.launch {
                                    val taskId = AutoSystemMonitor.beginTask(SystemSubsystem.MUSIC_STUDIO, "MusicGeneration")
                                    val started = System.currentTimeMillis()
                                    try {
                                        val generated = aiEngine.generateMusicComposition(prompt, selectedGenre, selectedMood)
                                        resultText = generated
                                        repository.deductCreditsIfAllowed(userId, cost, "music_studio")
                                        AutoSystemMonitor.completeTask(taskId, SystemSubsystem.MUSIC_STUDIO, System.currentTimeMillis() - started, true)
                                    } catch (e: Exception) {
                                        AutoSystemMonitor.completeTask(taskId, SystemSubsystem.MUSIC_STUDIO, System.currentTimeMillis() - started, false, e.message)
                                        errorMessage = e.localizedMessage ?: "حدث خطأ أثناء التأليف"
                                    } finally {
                                        isGenerating = false
                                    }
                                }
                            },
                            enabled = prompt.isNotBlank() && !isGenerating,
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MalikAmber, contentColor = Color(0xFF332000)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (isGenerating) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color(0xFF332000), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("جاري التأليف...")
                            } else {
                                Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("تأليف العمل ($cost عملة)")
                            }
                        }

                        // Audio Synthesizer Live Player Button
                        FilledTonalButton(
                            onClick = {
                                if (isPlayingTrack) {
                                    AudioSynthesizer.stop()
                                    isPlayingTrack = false
                                } else {
                                    isPlayingTrack = true
                                    scope.launch {
                                        AudioSynthesizer.playProceduralTrack(selectedGenre, selectedMood)
                                        isPlayingTrack = false
                                    }
                                }
                            },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isPlayingTrack) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isPlayingTrack) "إيقاف العزف" else "عزف النغمات")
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
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikAmber, MalikCyan)))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("المقطوعة والنوتات الموسيقية", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikAmber)
                            IconButton(onClick = { clipboardManager.setText(AnnotatedString(resultText ?: "")) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "نسخ", tint = MalikTextSecondary)
                            }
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
