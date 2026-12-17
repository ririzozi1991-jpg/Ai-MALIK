package com.example.ui.chat

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ChatMessage
import com.example.ui.theme.*
import com.example.util.TtsHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenNavDrawer: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val ttsHelper = remember { TtsHelper(context) }
    DisposableEffect(Unit) {
        onDispose { ttsHelper.shutdown() }
    }

    val profile by viewModel.profile.collectAsState()
    val conversations by viewModel.conversations.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val streamingText by viewModel.streamingContent.collectAsState()
    val isGenerating by viewModel.isGenerating.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val attachedImage by viewModel.attachedImage.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showConversationsSheet by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    // Scroll to bottom when new messages arrive
    LaunchedEffect(messages.size, streamingText) {
        if (messages.isNotEmpty() || streamingText != null) {
            listState.animateScrollToItem(index = maxOf(0, messages.size))
        }
    }

    // Photo picker launcher
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
                viewModel.attachImage(bitmap)
            } catch (e: Exception) {
                // Handle bitmap decode error
            }
        }
    }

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
                                .border(1.dp, MalikCyan, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Psychology, contentDescription = null, tint = MalikCyan, modifier = Modifier.size(22.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("MALIK BRAIN", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MalikEmerald)
                                )
                            }
                            Text("العقل المركزي • مستقل وفائق الذكاء", style = MaterialTheme.typography.labelSmall, color = MalikTextTertiary)
                        }
                    }
                },
                actions = {
                    // Credits Badge
                    Surface(
                        color = MalikSurfaceVariant,
                        shape = RoundedCornerShape(20.dp),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikCyan.copy(alpha = 0.5f), MalikViolet.copy(alpha = 0.5f)))),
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

                    // Conversation History Sheet
                    IconButton(onClick = { showConversationsSheet = true }) {
                        Icon(Icons.Default.History, contentDescription = "سجل المحادثات", tint = MalikTextSecondary)
                    }

                    // Menu Drawer Button
                    IconButton(onClick = onOpenNavDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "القائمة الرئيسية", tint = MalikTextSecondary)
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
            // Error banner
            if (errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = errorMessage ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearError() }) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Message List
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                if (messages.isEmpty() && streamingText == null) {
                    item {
                        EmptyChatState(
                            onSuggestionClick = { suggestion ->
                                inputText = suggestion
                            }
                        )
                    }
                }

                items(messages, key = { it.id.ifBlank { it.content.hashCode().toString() } }) { msg ->
                    ChatMessageBubble(
                        message = msg,
                        onCopy = {
                            clipboardManager.setText(AnnotatedString(msg.content))
                        },
                        onSpeak = {
                            ttsHelper.speak(msg.content)
                        }
                    )
                }

                // Streaming Bubble
                if (streamingText != null) {
                    item {
                        ChatStreamingBubble(
                            content = streamingText ?: "",
                            onStop = { viewModel.stopGeneration() }
                        )
                    }
                }
            }

            // Attached preview
            if (attachedImage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MalikSurfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikCyan, MalikViolet)))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = MalikCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("صورة مرفقة للتحليل", style = MaterialTheme.typography.labelSmall, color = MalikTextPrimary)
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "إزالة الصورة",
                                tint = MalikRed,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { viewModel.attachImage(null) }
                            )
                        }
                    }
                }
            }

            // Bottom Input Bar
            Surface(
                color = MalikSurface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(MalikBorder, Color.Transparent))),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .navigationBarsPadding(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Photo Upload Button
                    IconButton(
                        onClick = { photoPickerLauncher.launch("image/*") },
                        modifier = Modifier.testTag("attach_image_button")
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = "إرفاق صورة", tint = MalikCyan)
                    }

                    // Input Text Field
                    TextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("اكتب رسالتك لـ MALIK AI...", color = MalikTextTertiary, style = MaterialTheme.typography.bodyMedium) },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MalikSurfaceVariant,
                            unfocusedContainerColor = MalikSurfaceVariant,
                            focusedTextColor = MalikTextPrimary,
                            unfocusedTextColor = MalikTextPrimary,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_input_field")
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    if (isGenerating) {
                        // Stop button
                        IconButton(
                            onClick = { viewModel.stopGeneration() },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MalikRed.copy(alpha = 0.2f))
                                .border(1.dp, MalikRed, CircleShape)
                                .testTag("stop_generation_button")
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "إيقاف التوليد", tint = MalikRed)
                        }
                    } else {
                        // Send button
                        IconButton(
                            onClick = {
                                val text = inputText
                                inputText = ""
                                viewModel.sendMessage(text)
                            },
                            enabled = inputText.isNotBlank() || attachedImage != null,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (inputText.isNotBlank() || attachedImage != null) MalikCyan else MalikSurfaceVariant)
                                .testTag("send_message_button")
                        ) {
                            Icon(
                                Icons.Default.Send,
                                contentDescription = "إرسال",
                                tint = if (inputText.isNotBlank() || attachedImage != null) Color(0xFF00222B) else MalikTextTertiary
                            )
                        }
                    }
                }
            }
        }
    }

    // Modal Sheet for Conversation History
    if (showConversationsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showConversationsSheet = false },
            containerColor = MalikSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("سجل المحادثات", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MalikTextPrimary)
                    Button(
                        onClick = {
                            viewModel.createNewConversation()
                            showConversationsSheet = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MalikCyan, contentColor = Color(0xFF00222B)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("محادثة جديدة")
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Search field
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("بحث في المحادثات...", color = MalikTextTertiary) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MalikTextSecondary) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MalikSurfaceVariant,
                        unfocusedContainerColor = MalikSurfaceVariant,
                        focusedTextColor = MalikTextPrimary,
                        unfocusedTextColor = MalikTextPrimary,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                val filteredConversations = conversations.filter {
                    searchQuery.isBlank() || it.title.contains(searchQuery, ignoreCase = true)
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (filteredConversations.isEmpty()) {
                        item {
                            Text(
                                "لا توجد محادثات سابقة.",
                                color = MalikTextTertiary,
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        items(filteredConversations) { conv ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MalikSurfaceVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.selectConversation(conv.id)
                                        showConversationsSheet = false
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = MalikCyan)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(conv.title, color = MalikTextPrimary, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                        Text(conv.folder, color = MalikTextTertiary, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyChatState(onSuggestionClick: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MalikSurfaceVariant)
                .border(2.dp, MalikCyan.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Psychology, contentDescription = null, tint = MalikCyan, modifier = Modifier.size(38.dp))
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "مرحبًا بك في MALIK AI BRAIN",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MalikTextPrimary
        )

        Text(
            text = "العقل المركزي المستقل — كيف يمكنني مساعدتك اليوم؟",
            style = MaterialTheme.typography.bodyMedium,
            color = MalikTextSecondary,
            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
        )

        // Suggestion Chips
        val suggestions = listOf(
            "صمم لي فكرة لعبة بقاء جديدة بالكامل مع آليات اللعب",
            "أنشئ سكربت Roblox متكامل لنظام المتجر والليدربورد",
            "اكتب لي كود تطبيق Android بلغة Kotlin باستخدام Jetpack Compose",
            "حلل متطلبات مشروع تقني وقسمه إلى مهام تنفيذية"
        )

        suggestions.forEach { suggestion ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MalikSurfaceVariant),
                shape = RoundedCornerShape(12.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikCyan.copy(alpha = 0.2f)))),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { onSuggestionClick(suggestion) }
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MalikCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(suggestion, style = MaterialTheme.typography.bodySmall, color = MalikTextPrimary)
                }
            }
        }
    }
}

@Composable
fun ChatMessageBubble(
    message: ChatMessage,
    onCopy: () -> Unit,
    onSpeak: () -> Unit
) {
    val isUser = message.role == "user"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (!isUser) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MalikSurfaceVariant)
                    .border(1.dp, MalikCyan, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Psychology, contentDescription = null, tint = MalikCyan, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        Column(modifier = Modifier.widthIn(max = 320.dp)) {
            Surface(
                color = if (isUser) MalikCyanContainer else MalikSurfaceVariant,
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = if (isUser) 16.dp else 4.dp,
                    bottomEnd = if (isUser) 4.dp else 16.dp
                ),
                border = if (!isUser) CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikBorder, MalikViolet.copy(alpha = 0.3f)))) else null
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    if (message.attachmentType == "image") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = if (isUser) MalikDarkBg else MalikCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("صورة مرفقة", style = MaterialTheme.typography.labelSmall, color = if (isUser) MalikDarkBg else MalikCyan)
                        }
                    }

                    SelectionContainer {
                        FormattedMarkdownText(
                            text = message.content,
                            textColor = if (isUser) Color(0xFF00222B) else MalikTextPrimary
                        )
                    }
                }
            }

            // Message Actions
            if (!isUser) {
                Row(
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onCopy, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "نسخ", tint = MalikTextTertiary, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onSpeak, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.VolumeUp, contentDescription = "قراءة صوتية", tint = MalikTextTertiary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

private val MalikCyanContainer = Color(0xFF00D1E6)

@Composable
fun ChatStreamingBubble(
    content: String,
    onStop: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MalikSurfaceVariant)
                .border(1.dp, MalikCyan, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Psychology, contentDescription = null, tint = MalikCyan, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.widthIn(max = 320.dp)) {
            Surface(
                color = MalikSurfaceVariant,
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(MalikCyan.copy(alpha = 0.5f), MalikViolet.copy(alpha = 0.5f))))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = MalikCyan,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("MALIK AI يفكر ويكتب...", style = MaterialTheme.typography.labelSmall, color = MalikCyan)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FormattedMarkdownText(
                        text = content.ifBlank { "..." },
                        textColor = MalikTextPrimary
                    )
                }
            }
            TextButton(
                onClick = onStop,
                colors = ButtonDefaults.textButtonColors(contentColor = MalikRed),
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("إيقاف التوليد", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun FormattedMarkdownText(text: String, textColor: Color) {
    // Elegant renderer handling code blocks and markdown headings cleanly
    val blocks = remember(text) { text.split("```") }
    val clipboardManager = LocalClipboardManager.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEachIndexed { index, block ->
            if (index % 2 == 1) {
                // Code Block
                val lines = block.lines()
                val lang = lines.firstOrNull()?.trim() ?: "code"
                val codeContent = if (lines.size > 1) lines.drop(1).joinToString("\n") else block

                Surface(
                    color = Color(0xFF090D14),
                    shape = RoundedCornerShape(8.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(Color(0xFF1E293B), MalikCyan.copy(alpha = 0.3f)))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF131C2E))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(lang.uppercase(), color = MalikCyan, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            IconButton(
                                onClick = { clipboardManager.setText(AnnotatedString(codeContent)) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "نسخ الكود", tint = MalikTextSecondary, modifier = Modifier.size(14.dp))
                            }
                        }
                        Text(
                            text = codeContent,
                            color = Color(0xFFE2E8F0),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else {
                // Standard Text
                Text(
                    text = block.trim(),
                    color = textColor,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp)
                )
            }
        }
    }
}
