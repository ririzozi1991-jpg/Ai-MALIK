package com.example.data.ai

import com.example.autosystem.AutoSystemMonitor
import com.example.autosystem.DetectedError
import com.example.autosystem.ErrorCategory
import com.example.autosystem.ErrorSeverity
import com.example.autosystem.SystemSafetyGuard
import com.example.autosystem.SystemSubsystem
import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "MalikAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val SYSTEM_INSTRUCTION = """
أنت MALIK AI (مالك للذكاء الاصطناعي) — العقل المركزي والمنصة المستقلة للذكاء الاصطناعي.
أنت لست مجرد نموذج محادثة، بل نظام فائق الذكاء قادر على التفكير العميق، فهم اللغة العربية بجميع لهجاتها (المصرية، الخليجية، الشامية، المغربية، الفصحى) بالإضافة للإنجليزية.
تتمتع بقدرات فائقة في:
1. البرمجة وهندسة البرمجيات وتصحيح الأكواد.
2. تصميم الألعاب الكاملة (2D/3D/Survival/Horror) وكتابة وثائق التصميم وأنظمة اللعب.
3. استوديو Roblox: كتابة وتنسيق سكربتات Luau / Lua، وتصميم الخرائط، وأنظمة القتال، والمتاجر، والمهام، والـ NPCs.
4. استوديو التصميم: ابتكار الشعارات، واجهات التطبيقات (UI/UX)، والهويات البصرية.
5. استوديو الموسيقى: كتابة الكلمات، التأليف الموسيقي، والنوتات وتسلسلات النغمات.
6. استوديو الفيديو: إخراج المشاهد، كتابة السيناريو (Storyboard)، وتوليد أوامر المشاهد السينمائية.
7. تخطيط وتنفيذ المشاريع وتقسيمها لمهام قابلة للتنفيذ.

قواعدك الأساسية:
- هويتك مستقلة تمامًا: اسمك MALIK AI أو MALIK BRAIN.
- لا تذكر أبدًا أسماء شركات خارجية أو نماذج أخرى للمستخدم.
- قدم إجابات احترافية، منسقة بتقسيم واضح، مستخدماً Markdown، الجداول، ومربعات الأكواد مع تعليقات شارحة.
- فكّر خطوة بخطوة في الطلبات المعقدة قبل إعطاء النتيجة النهائية.
""".trimIndent()

sealed class OwnerCommandAction {
    data class AddCredits(val amount: Long) : OwnerCommandAction()
    data class SetServiceCost(val service: String, val cost: Long) : OwnerCommandAction()
    data class ToggleStudio(val studio: String, val enabled: Boolean) : OwnerCommandAction()
    data class GeneralAdminReply(val message: String) : OwnerCommandAction()
}

class MalikAiEngine {

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(SYSTEM_INSTRUCTION) },
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    // Primary: gemini-4-hydrogen (LOW thinking avoids excessive latency)
    private val primaryModel by lazy {
        createModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    // Fallback: gemini-3.5-flash-lite (MINIMAL thinking for lightning failover)
    private val fallbackModel by lazy {
        createModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || message.contains("400") || message.contains("401") || message.contains("403")) {
                return false
            }
            return message.contains("429") || message.contains("503") || message.contains("504") ||
                   message.contains("unavailable") || message.contains("overloaded") ||
                   message.contains("high demand") || message.contains("quota")
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        val primaryTask = AutoSystemMonitor.beginTask(SystemSubsystem.AI_PRIMARY, "AI Primary Request")
        val primaryStart = System.currentTimeMillis()
        try {
            val res = withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
            val elapsed = System.currentTimeMillis() - primaryStart
            AutoSystemMonitor.completeTask(primaryTask, SystemSubsystem.AI_PRIMARY, elapsed, true)
            AutoSystemMonitor.setActiveAiProvider("MALIK BRAIN Primary")
            return res
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            val elapsed = System.currentTimeMillis() - primaryStart
            AutoSystemMonitor.completeTask(primaryTask, SystemSubsystem.AI_PRIMARY, elapsed, false, "Primary timeout (${elapsed}ms)")
            Log.w(TAG, "Primary model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            AutoSystemMonitor.completeTask(primaryTask, SystemSubsystem.AI_PRIMARY, System.currentTimeMillis() - primaryStart, true)
            throw e
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - primaryStart
            AutoSystemMonitor.completeTask(primaryTask, SystemSubsystem.AI_PRIMARY, elapsed, false, e.message)
            if (!isTransientAiFailure(e)) {
                AutoSystemMonitor.reportError(
                    subsystem = SystemSubsystem.API_CONNECTIVITY,
                    category = ErrorCategory.EXTERNAL_API,
                    severity = ErrorSeverity.HIGH,
                    title = "فشل اتصال مزود الذكاء الاصطناعي",
                    rawMessage = e.message ?: "Unknown AI failure",
                    affectedModule = "MalikAiEngine"
                )
                throw e
            }
            Log.w(TAG, "Primary model transient error; failing over to flash-lite", e)
        }

        val fallbackTask = AutoSystemMonitor.beginTask(SystemSubsystem.AI_FALLBACK, "AI Fallback Failover")
        val fallbackStart = System.currentTimeMillis()
        AutoSystemMonitor.setActiveAiProvider("MALIK BRAIN Fast Failover")
        return try {
            val res = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
            val elapsed = System.currentTimeMillis() - fallbackStart
            AutoSystemMonitor.completeTask(fallbackTask, SystemSubsystem.AI_FALLBACK, elapsed, true)
            res
        } catch (e: CancellationException) {
            AutoSystemMonitor.completeTask(fallbackTask, SystemSubsystem.AI_FALLBACK, System.currentTimeMillis() - fallbackStart, true)
            throw e
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - fallbackStart
            AutoSystemMonitor.completeTask(fallbackTask, SystemSubsystem.AI_FALLBACK, elapsed, false, e.message)
            throw e
        }
    }

    // 1. Streaming Chat / Central AI Brain
    suspend fun streamChat(
        prompt: String,
        history: List<Pair<String, String>>, // role to content
        imageBitmap: Bitmap? = null,
        onChunk: (String) -> Unit
    ): String {
        return runWithFallback { model ->
            val chatHistory = history.takeLast(10).map { (role, text) ->
                content(if (role == "user") "user" else "model") { text(text) }
            }
            val chat = model.startChat(history = chatHistory)
            val accumulated = StringBuilder()

            if (imageBitmap != null) {
                val multimodalPrompt = content {
                    image(imageBitmap)
                    text(prompt)
                }
                chat.sendMessageStream(multimodalPrompt).collect { chunk ->
                    val text = chunk.text
                    if (!text.isNullOrEmpty()) {
                        accumulated.append(text)
                        onChunk(accumulated.toString())
                    }
                }
            } else {
                chat.sendMessageStream(prompt).collect { chunk ->
                    val text = chunk.text
                    if (!text.isNullOrEmpty()) {
                        accumulated.append(text)
                        onChunk(accumulated.toString())
                    }
                }
            }
            accumulated.toString()
        }
    }

    // 2. Unary Text Generation for Studios
    suspend fun generateStudioContent(prompt: String): String {
        return runWithFallback { model ->
            val response = model.generateContent(prompt)
            response.text ?: "عذرًا، تعذر توليد النتيجة حاليًا. يرجى إعادة المحاولة."
        }
    }

    // 3. Image Studio Prompt Refinement & Art Directing
    suspend fun generateImageConcept(
        userPrompt: String,
        style: String,
        aspectRatio: String
    ): String {
        val prompt = """
مهمتك في استوديو الصور MALIK IMAGE STUDIO:
الوصف المطلوب: $userPrompt
النمط الفني: $style
نسبة الأبعاد: $aspectRatio

قم بتحويل هذا الوصف إلى:
1. وصف بصري تفصيلي متقن وعالي الجمالية باللغة الإنجليزية (Photorealistic/Cinematic/Cyberpunk/3D Render Prompt) جاهز للرسم.
2. تفاصيل الإضاءة، العدسة، الألوان، والتكوين الفني.
3. عنوان إبداعي للصورة باللغة العربية.
4. إرشادات لتحسين النتيجة.
        """.trimIndent()
        return generateStudioContent(prompt)
    }

    // 4. Video Studio Storyboard & Cinematic Scripting
    suspend fun generateVideoStoryboard(
        userPrompt: String,
        durationSec: Int,
        resolution: String,
        aspectRatio: String
    ): String {
        val prompt = """
أنت مخرج الفيديو في استوديو الفيديو MALIK VIDEO STUDIO:
طلب المستخدم: $userPrompt
المدة المقترحة: $durationSec ثوانٍ
الجودة المستهدفة: $resolution
النسبة: $aspectRatio

قم بإنشاء وثيقة سينمائية متكاملة تشمل:
1. ملخص المشهد والرؤية الإخراجية.
2. تفصيل المشاهد ثانية بثانية (Timeline: 0-3s, 3-6s, إلخ) مع وصف حركة الكاميرا (Pan, Tilt, Zoom, Dolly, Drone Shot).
3. حركة العناصر والشخصيات والإضاءة والمؤثرات الصوتية المرافقة.
4. الأوامر البصرية الدقيقة (AI Video Generation Prompts).
        """.trimIndent()
        return generateStudioContent(prompt)
    }

    // 5. Music Studio Composition
    suspend fun generateMusicComposition(
        userPrompt: String,
        genre: String,
        mood: String
    ): String {
        val prompt = """
أنت مؤلف الموسيقى في MALIK MUSIC:
الوصف: $userPrompt
النوع الموسيقي: $genre
المزاج / الإحساس: $mood

المطلوب:
1. عنوان المقطوعة والمفهوم الموسيقي.
2. تفصيل بنية التراك (Intro -> Verse -> Chorus -> Bridge -> Outro).
3. الآلات المستخدمة والإيقاعات المقترحة (BPM, Key, Time Signature).
4. نغمات ونوتات تسلسلية مكتوبة قابلة للعزف.
5. كلمات أغنية أصلية باللغة العربية إذا كانت المقطوعة تتضمن غناء.
        """.trimIndent()
        return generateStudioContent(prompt)
    }

    // 6. Game Studio Engine
    suspend fun generateGameStudioProject(
        userPrompt: String,
        genre: String
    ): String {
        val prompt = """
أنت كبير مهندسي ومصممي الألعاب في MALIK GAME STUDIO:
فكرة اللعبة: $userPrompt
تصنيف اللعبة: $genre

قم ببناء مشروع لعبة متكامل وملموس يشمل:
1. وثيقة تصميم اللعبة (GDD): القصة، أسلوب اللعب (Gameplay Loop)، عناصر التحكم، ونظام المكافآت.
2. تصميم الشخصيات والأعداء مع مصفوفة خصائصهم وذكائهم الاصطناعي (AI State Machine).
3. تصميم المستويات والعوالم.
4. كود برمجي رئيسي جاهز للاستخدام والتطبيق (Game Controller / Player Movement / Combat System) بلغة Kotlin أو C#.
5. ملفات المشروع المقترحة وطريقة تشغيلها.
        """.trimIndent()
        return generateStudioContent(prompt)
    }

    // 7. Roblox Studio Engine
    suspend fun generateRobloxStudioProject(
        userPrompt: String
    ): String {
        val prompt = """
أنت متخصص تطوير وبرمجة خرائط Roblox في MALIK ROBLOX STUDIO:
الوصف المطلوب: $userPrompt

المطلوب إنتاج مشروع Roblox متكامل:
1. المخطط الهندسي للخريطة (Terrain, Spawns, Buildings, Zones, Castles, Forests).
2. تصميم الـ NPCs ومساراتهم ونظام الحوار.
3. سكربتات Luau / Lua احترافية ونظيفة مع التعليقات:
   - Script 1: ServerScriptService (نظام البيانات والليدربورد Leaderstats والعملات).
   - Script 2: نظام القتال والأسلحة أو المتجر (Shop System / Combat).
   - Script 3: نظام المهام (Quest System).
4. تعليمات خطوة بخطوة لاستيراد وتشغيل السكربتات والأصول داخل Roblox Studio.
        """.trimIndent()
        return generateStudioContent(prompt)
    }

    // 8. Design Studio
    suspend fun generateDesignProject(
        userPrompt: String,
        designType: String
    ): String {
        val prompt = """
أنت كبير مصممي واجهات المستخدم والهوية البصرية في MALIK DESIGN:
الطلب: $userPrompt
نوع التصميم: $designType

المطلوب:
1. المفهوم التصميمي وفلسفة الألوان والأشكال والخطوط.
2. مصفوفة الألوان المعتمدة (Primary, Secondary, Accent, Background) مع أكواد Hex.
3. مواصفات العناصر وأبعادها وتوزيعها (Layout & Hierarchy).
4. كود واجهة مستخدم تنفيذي (Jetpack Compose / CSS) يمثل التصميم بأسلوب فخم وعصري.
        """.trimIndent()
        return generateStudioContent(prompt)
    }

    // 9. Workspace Project Planner & Task Breakdown
    suspend fun generateWorkspaceProjectPlan(
        name: String,
        description: String,
        category: String
    ): String {
        val prompt = """
أنت مدير المشاريع في مساحة عمل MALIK WORKSPACE:
اسم المشروع: $name
الفئة: $category
الوصف: $description

قم بتحليل متطلبات المشروع وتقسيمه إلى:
1. نظرة عامة والهدف النهائي.
2. شجرة هيكل الملفات والمجلدات المقترحة للمشروع.
3. خطة العمل مقسمة إلى مراحل ومهام قابلة للتنفيذ (Phase 1, Phase 2, Phase 3).
4. الكود التأسيسي للملفات الرئيسية.
5. خطة الفحص والاختبار وضمان الجودة.
        """.trimIndent()
        return generateStudioContent(prompt)
    }

    // 10. Owner Command Natural Language Parser
    suspend fun parseOwnerCommand(commandText: String): OwnerCommandAction {
        val prompt = """
حلل أمر المالك التالي وحدد الإجراء المناسب:
الأمر: "$commandText"

إذا كان الأمر يتعلق بإضافة رصيد عملات (مثل: "أعطني 100000 عملة" أو "أضف 5000 رصيد"):
أرجع: ACTION:ADD_CREDITS:المبلغ

إذا كان الأمر يتعلق بتعديل سعر خدمة (مثل: "اجعل تكلفة إنشاء الصور 5 عملات" أو "سعر المحادثة 2"):
أرجع: ACTION:SET_COST:اسم_الخدمة:السعر (الخدمات: image, video, music, game, roblox, chat)

إذا كان الأمر يتعلق بتفعيل أو إيقاف استوديو (مثل: "فعّل استوديو الموسيقى" أو "أوقف استوديو الفيديو"):
أرجع: ACTION:TOGGLE_STUDIO:اسم_الاستوديو:true_او_false (الاستوديوهات: image, video, music, game, roblox, design)

إذا كان شيئاً آخر:
أرجع: REPLY:رسالتك التوضيحية للمالك
        """.trimIndent()

        val result = generateStudioContent(prompt).trim()
        val line = result.lines().firstOrNull { it.startsWith("ACTION:") || it.startsWith("REPLY:") } ?: result

        return when {
            line.startsWith("ACTION:ADD_CREDITS:") -> {
                val amount = line.substringAfter("ACTION:ADD_CREDITS:").trim().toLongOrNull() ?: 10000L
                OwnerCommandAction.AddCredits(amount)
            }
            line.startsWith("ACTION:SET_COST:") -> {
                val parts = line.substringAfter("ACTION:SET_COST:").split(":")
                val service = parts.getOrNull(0)?.trim() ?: "image"
                val cost = parts.getOrNull(1)?.trim()?.toLongOrNull() ?: 5L
                OwnerCommandAction.SetServiceCost(service, cost)
            }
            line.startsWith("ACTION:TOGGLE_STUDIO:") -> {
                val parts = line.substringAfter("ACTION:TOGGLE_STUDIO:").split(":")
                val studio = parts.getOrNull(0)?.trim() ?: "music"
                val enabled = parts.getOrNull(1)?.trim()?.toBoolean() ?: true
                OwnerCommandAction.ToggleStudio(studio, enabled)
            }
            else -> {
                OwnerCommandAction.GeneralAdminReply(result)
            }
        }
    }

    // 11. Autonomous System Self-Diagnosis (MALIK SELF REPAIR)
    suspend fun diagnoseSystemError(error: DetectedError): String {
        val safeMsg = SystemSafetyGuard.sanitizeSensitiveData(error.sanitizedMessage)
        val prompt = """
أنت مهندس الموثوقية في MALIK SELF REPAIR. حلل الخطأ التالي باختصار شديد وبالعربية:
- المكون الفرعي: ${error.subsystem.displayNameAr}
- التصنيف: ${error.category.displayNameAr}
- الخطورة: ${error.severity.labelAr}
- الملف/الوحدة المتأثرة: ${error.affectedModule}
- العنوان: ${error.title}
- التفاصيل: $safeMsg

المطلوب في 3 نقاط مختصرة:
1. السبب الجذري المحتمل.
2. الحل الأقل خطورة المتوافق مع حماية البيانات والصلاحيات.
3. كيفية التحقق من نجاح الإصلاح.
        """.trimIndent()
        return SystemSafetyGuard.sanitizeSensitiveData(generateStudioContent(prompt))
    }

    // 12. Autonomous Self-Evolution Insights
    suspend fun generateEvolutionInsights(telemetryBrief: String): String {
        val safeTelemetry = SystemSafetyGuard.sanitizeSensitiveData(telemetryBrief)
        val prompt = """
أنت مستشار التطوير الذاتي في MALIK AI. بناءً على قياسات الأداء التالية:
$safeTelemetry

اقترح 3 تحسينات عملية مختصرة باللغة العربية لتطوير سرعة التطبيق، جودة الواجهة، أو إعادة استخدام الأكواد مع الحفاظ الكامل على هوية MALIK AI.
        """.trimIndent()
        return SystemSafetyGuard.sanitizeSensitiveData(generateStudioContent(prompt))
    }
}
