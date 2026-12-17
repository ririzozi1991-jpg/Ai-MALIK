package com.example.ui.chat

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.autosystem.AutoSystemMonitor
import com.example.autosystem.ErrorCategory
import com.example.autosystem.ErrorSeverity
import com.example.autosystem.SystemSubsystem
import com.example.data.ai.MalikAiEngine
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.UserProfile
import com.example.data.repository.FirestoreRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

private const val TAG = "ChatViewModel"

class ChatViewModel(
    private val userId: String,
    private val repository: FirestoreRepository,
    private val aiEngine: MalikAiEngine = MalikAiEngine()
) : ViewModel() {

    val profile: StateFlow<UserProfile?> = repository.observeProfile(userId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val conversations: StateFlow<List<Conversation>> = repository.observeConversations(userId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _currentConversationId = MutableStateFlow<String?>(null)
    val currentConversationId: StateFlow<String?> = _currentConversationId.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _streamingContent = MutableStateFlow<String?>(null)
    val streamingContent: StateFlow<String?> = _streamingContent.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _attachedImage = MutableStateFlow<Bitmap?>(null)
    val attachedImage: StateFlow<Bitmap?> = _attachedImage.asStateFlow()

    private var activeGenerationJob: Job? = null
    private var messagesObserverJob: Job? = null

    init {
        // Automatically select latest conversation or prepare new
        viewModelScope.launch {
            conversations.collectLatest { list ->
                if (_currentConversationId.value == null && list.isNotEmpty()) {
                    selectConversation(list.first().id)
                }
            }
        }
    }

    fun selectConversation(conversationId: String) {
        _currentConversationId.value = conversationId
        _errorMessage.value = null
        messagesObserverJob?.cancel()
        messagesObserverJob = viewModelScope.launch {
            repository.observeMessages(userId, conversationId).collect { msgList ->
                _messages.value = msgList
            }
        }
    }

    fun createNewConversation(title: String = "محادثة جديدة") {
        viewModelScope.launch {
            val result = repository.createConversation(userId, title)
            result.onSuccess { newId ->
                selectConversation(newId)
            }.onFailure { err ->
                _errorMessage.value = "فشل إنشاء محادثة: ${err.message}"
            }
        }
    }

    fun attachImage(bitmap: Bitmap?) {
        if (bitmap != null && (bitmap.width <= 0 || bitmap.height <= 0)) {
            AutoSystemMonitor.reportError(
                subsystem = SystemSubsystem.FILE_UPLOAD,
                category = ErrorCategory.UPLOAD_FAILURE,
                severity = ErrorSeverity.MEDIUM,
                title = "مرفق صورة غير صالح",
                rawMessage = "تم رفض صورة مرفقة بأبعاد غير صالحة (${bitmap.width}x${bitmap.height})",
                affectedModule = "ChatViewModel.attachImage"
            )
            _errorMessage.value = "الصورة المرفقة غير صالحة."
            return
        }
        _attachedImage.value = bitmap
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _isGenerating.value = false
        _streamingContent.value = null
    }

    fun sendMessage(userText: String) {
        if (userText.isBlank() && _attachedImage.value == null) return
        if (_isGenerating.value) return

        val userCredits = profile.value?.credits ?: 0L
        val isOwner = repository.isCurrentUserOwner()

        if (!isOwner && userCredits < 1L) {
            _errorMessage.value = "رصيدك غير كافٍ. يلزم 1 عملة للمتابعة. يرجى الترقية أو التواصل مع المالك."
            return
        }

        val convId = _currentConversationId.value ?: run {
            // Create conversation first with first words as title
            val autoTitle = userText.take(30).ifBlank { "محادثة جديدة" }
            viewModelScope.launch {
                val res = repository.createConversation(userId, autoTitle)
                res.onSuccess { newId ->
                    _currentConversationId.value = newId
                    sendMessageInternal(newId, userText)
                }.onFailure {
                    _errorMessage.value = "تعذر بدء المحادثة: ${it.message}"
                }
            }
            return
        }

        sendMessageInternal(convId, userText)
    }

    private fun sendMessageInternal(conversationId: String, userText: String) {
        activeGenerationJob?.cancel()
        val bitmapToUse = _attachedImage.value
        _attachedImage.value = null // consume attachment
        _isGenerating.value = true
        _streamingContent.value = ""
        _errorMessage.value = null

        activeGenerationJob = viewModelScope.launch {
            val chatTaskId = AutoSystemMonitor.beginTask(SystemSubsystem.FRONTEND_UI, "ChatResponse")
            val startedMs = System.currentTimeMillis()
            try {
                // 1. Add User Message to Firestore
                val attachmentType = if (bitmapToUse != null) "image" else "none"
                repository.addMessage(
                    userId = userId,
                    conversationId = conversationId,
                    role = "user",
                    content = userText,
                    attachmentType = attachmentType
                )

                // 2. Prepare History for Context
                val history = _messages.value.map { it.role to it.content }

                // 3. Stream from Central AI Brain
                val reply = aiEngine.streamChat(
                    prompt = userText,
                    history = history,
                    imageBitmap = bitmapToUse
                ) { chunk ->
                    _streamingContent.value = chunk
                }

                // 4. Save model response to Firestore
                if (reply.isNotBlank()) {
                    repository.addMessage(
                        userId = userId,
                        conversationId = conversationId,
                        role = "model",
                        content = reply
                    )
                    // Deduct credit
                    repository.deductCreditsIfAllowed(userId, 1L, "chat")
                }
                AutoSystemMonitor.completeTask(chatTaskId, SystemSubsystem.FRONTEND_UI, System.currentTimeMillis() - startedMs, true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                AutoSystemMonitor.completeTask(chatTaskId, SystemSubsystem.FRONTEND_UI, System.currentTimeMillis() - startedMs, true)
                Log.d(TAG, "Generation stopped by user")
            } catch (e: Exception) {
                AutoSystemMonitor.completeTask(chatTaskId, SystemSubsystem.FRONTEND_UI, System.currentTimeMillis() - startedMs, false, e.message)
                Log.e(TAG, "Error in streamChat: ${e.message}", e)
                _errorMessage.value = e.localizedMessage ?: "حدث خطأ أثناء المحادثة"
            } finally {
                _isGenerating.value = false
                _streamingContent.value = null
            }
        }
    }

    fun regenerateLastMessage() {
        val lastUserMsg = _messages.value.lastOrNull { it.role == "user" } ?: return
        sendMessage(lastUserMsg.content)
    }
}
