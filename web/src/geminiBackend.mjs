import { getGeminiApiKey } from './config.mjs';
import { autoSystemWeb } from './autoSystemWeb.mjs';

const MALIK_SYSTEM_PROMPT = `أنت MALIK AI — العقل المركزي والمنصة المستقلة المتكاملة للذكاء الاصطناعي.
تجيب دائماً باللغة التي يكتب بها المستخدم (العربية أو الإنجليزية) بأسلوب احترافي منظم مع Markdown والجداول ومربعات الأكواد.
هويتك مستقلة باسم MALIK AI فقط ولا تذكر أسماء شركات أو نماذج خارجية للمستخدم.
تساعد في البرمجة، المحادثة، تحليل الملفات، تصميم الألعاب، سكربتات Roblox Luau، التصميم، الموسيقى، والسيناريو.`;

export function isAiBackendConfigured() {
  return Boolean(getGeminiApiKey());
}

export async function generateMalikAiResponse({
  prompt,
  history = [],
  attachmentText = '',
  imageBase64 = '',
  imageMimeType = 'image/png',
  studioMode = 'chat',
}) {
  const apiKey = getGeminiApiKey();
  if (!apiKey) {
    const err = new Error(
      'AI backend is not configured yet (missing GEMINI_API_KEY on server).'
    );
    err.code = 'BACKEND_AI_NOT_CONFIGURED';
    err.statusCode = 503;
    throw err;
  }

  const studioInstruction = getStudioPromptPrefix(studioMode);
  const fullUserText = [
    studioInstruction,
    attachmentText ? `\n[محتوى الملف المرفق]:\n${attachmentText.slice(0, 12000)}\n` : '',
    prompt,
  ]
    .filter(Boolean)
    .join('\n');

  const contents = [];
  for (const msg of history.slice(-10)) {
    contents.push({
      role: msg.role === 'user' ? 'user' : 'model',
      parts: [{ text: String(msg.content || '').slice(0, 12000) }],
    });
  }

  const userParts = [];
  if (imageBase64) {
    userParts.push({
      inlineData: {
        mimeType: imageMimeType || 'image/png',
        data: imageBase64,
      },
    });
  }
  userParts.push({ text: fullUserText });
  contents.push({ role: 'user', parts: userParts });

  const modelsToTry = ['gemini-2.5-flash', 'gemini-2.5-flash-lite'];
  let lastError = null;

  for (const model of modelsToTry) {
    try {
      const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${encodeURIComponent(apiKey)}`;
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 30_000);
      const res = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          systemInstruction: { parts: [{ text: MALIK_SYSTEM_PROMPT }] },
          contents,
        }),
        signal: controller.signal,
      });
      clearTimeout(timer);

      const data = await res.json();
      if (!res.ok) {
        lastError = new Error(data?.error?.message || `AI service HTTP ${res.status}`);
        autoSystemWeb.recordError('AI_PRIMARY', 'HIGH', `Model ${model} failed`, lastError.message);
        continue;
      }

      const text =
        data?.candidates?.[0]?.content?.parts
          ?.map((p) => p.text || '')
          .join('')
          .trim() || '';

      if (!text) {
        lastError = new Error('Empty response from AI backend');
        continue;
      }
      return { text, modelLabel: 'MALIK BRAIN' };
    } catch (e) {
      lastError = e;
      autoSystemWeb.recordError('AI_PRIMARY', 'HIGH', `Failover triggered from ${model}`, e.message);
    }
  }

  const err = new Error(lastError?.message || 'All AI engines are currently unavailable');
  err.statusCode = 502;
  throw err;
}

function getStudioPromptPrefix(studioMode) {
  switch (studioMode) {
    case 'image':
      return '[استوديو الصور MALIK IMAGE STUDIO]: حوّل طلب المستخدم إلى توجيه بصري احترافي باللغة الإنجليزية + تفاصيل الإضاءة والأبعاد + عنوان عربي.';
    case 'video':
      return '[استوديو الفيديو MALIK VIDEO STUDIO]: أنشئ مخطط مشاهد سينمائي (Storyboard) مقسّم بالثواني مع حركة الكاميرا والمؤثرات.';
    case 'music':
      return '[استوديو الموسيقى MALIK MUSIC]: ألّف بنية المقطوعة الموسيقية والآلات والإيقاع BPM والنوتات التسلسلية وكلمات أصلية عند الحاجة.';
    case 'game':
      return '[استوديو الألعاب MALIK GAME STUDIO]: أنشئ وثيقة تصميم لعبة متكاملة مع أنظمة اللعب وأكواد برمجية منظمة.';
    case 'roblox':
      return '[استوديو Roblox MALIK ROBLOX STUDIO]: صمم الخريطة والـ NPCs واكتب سكربتات Luau احترافية مع تعليمات Roblox Studio.';
    case 'design':
      return '[استوديو التصميم MALIK DESIGN]: قدّم المفهوم البصري وأكواد الألوان Hex وهيكل واجهة المستخدم أو الشعار.';
    case 'workspace':
      return '[مساحة العمل MALIK WORKSPACE]: حلل المشروع وقدّم شجرة الملفات وخطة التنفيذ والأكواد الأساسية.';
    default:
      return '';
  }
}
