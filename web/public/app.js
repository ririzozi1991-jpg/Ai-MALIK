import { I18N, t } from './i18n.js';
import { renderSafeMarkdown } from './markdown.js';

const STORAGE_KEYS = {
  lang: 'malik_lang',
  theme: 'malik_theme',
  token: 'malik_id_token',
  user: 'malik_user',
};

const bootstrapEl = document.getElementById('malik-bootstrap');
let bootstrapData = { route: window.location.pathname, is404: false, siteMeta: {} };
try {
  if (bootstrapEl && bootstrapEl.textContent) {
    bootstrapData = JSON.parse(bootstrapEl.textContent);
  }
} catch {
  // Ignore malformed bootstrap
}

const state = {
  route: bootstrapData.is404 ? '/__404__' : (window.location.pathname || '/'),
  is404: Boolean(bootstrapData.is404),
  lang: localStorage.getItem(STORAGE_KEYS.lang) === 'en' ? 'en' : 'ar',
  theme: localStorage.getItem(STORAGE_KEYS.theme) === 'light' ? 'light' : 'dark',
  token: localStorage.getItem(STORAGE_KEYS.token) || '',
  user: safeJsonParse(localStorage.getItem(STORAGE_KEYS.user), null),
  siteMeta: bootstrapData.siteMeta || {},
  health: null,
  mobileMenuOpen: false,
  // Page states
  chat: {
    conversations: [],
    activeId: '',
    messages: [],
    search: '',
    input: '',
    attachmentName: '',
    attachmentText: '',
    imageBase64: '',
    imageMimeType: '',
    loading: false,
    abortCtrl: null,
    errorMsg: '',
    loadedOnce: false,
  },
  studio: {
    activeTab: 'image',
    prompt: '',
    output: '',
    loading: false,
    errorMsg: '',
    saveStatus: '',
  },
  workspace: {
    projects: [],
    loading: false,
    errorMsg: '',
    loadedOnce: false,
  },
  account: {
    profile: null,
    transactions: [],
    loading: false,
    errorMsg: '',
    statusMsg: '',
    loadedOnce: false,
  },
  support: {
    tickets: [],
    loading: false,
    errorMsg: '',
    statusMsg: '',
    loadedOnce: false,
  },
  owner: {
    dashboard: null,
    loading: false,
    errorMsg: '',
    statusMsg: '',
    loadedOnce: false,
  },
  authBanner: { type: '', text: '' },
};

function safeJsonParse(raw, fallback) {
  try {
    return raw ? JSON.parse(raw) : fallback;
  } catch {
    return fallback;
  }
}

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function tr(ar, en) {
  return state.lang === 'ar' ? ar : en;
}

function applyDocumentPrefs() {
  const html = document.documentElement;
  html.lang = state.lang;
  html.dir = state.lang === 'ar' ? 'rtl' : 'ltr';
  html.setAttribute('data-theme', state.theme);
}

function saveSession(token, user) {
  state.token = token || '';
  state.user = user || null;
  if (token) localStorage.setItem(STORAGE_KEYS.token, token);
  else localStorage.removeItem(STORAGE_KEYS.token);
  if (user) localStorage.setItem(STORAGE_KEYS.user, JSON.stringify(user));
  else localStorage.removeItem(STORAGE_KEYS.user);
}

function clearSession() {
  saveSession('', null);
  state.account.loadedOnce = false;
  state.chat.loadedOnce = false;
  state.workspace.loadedOnce = false;
  state.support.loadedOnce = false;
  state.owner.loadedOnce = false;
  state.owner.dashboard = null;
}

async function apiFetch(url, options = {}) {
  const headers = { ...(options.headers || {}) };
  if (state.token && !headers.Authorization) {
    headers.Authorization = `Bearer ${state.token}`;
  }
  if (options.body && typeof options.body === 'object' && !(options.body instanceof FormData)) {
    headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(options.body);
  }
  const res = await fetch(url, { ...options, headers });
  let data = null;
  try {
    data = await res.json();
  } catch {
    data = { ok: false, messageEn: `HTTP ${res.status}` };
  }
  if (res.status === 401 && url !== '/api/auth/login' && url !== '/api/auth/register') {
    if (data?.code === 'INVALID_SESSION') {
      clearSession();
    }
  }
  return { status: res.status, ok: res.ok, data };
}

function localizedApiError(resData, fallbackAr, fallbackEn) {
  if (!resData) return tr(fallbackAr, fallbackEn);
  if (resData.code === 'BACKEND_AI_NOT_CONFIGURED') {
    return tr(
      'خدمة الذكاء الاصطناعي على الخادم تتطلب ضبط GEMINI_API_KEY في متغيرات البيئة.',
      'Server AI requires GEMINI_API_KEY in backend environment variables.'
    );
  }
  if (resData.code === 'FIREBASE_WEB_API_KEY_REQUIRED') {
    return tr(
      'نظام الحسابات على الويب يتطلب ضبط FIREBASE_WEB_API_KEY في الخادم للربط مع مشروع Firebase المشترك.',
      'Web authentication requires FIREBASE_WEB_API_KEY configured on the server.'
    );
  }
  return state.lang === 'ar'
    ? (resData.messageAr || resData.messageEn || fallbackAr)
    : (resData.messageEn || resData.messageAr || fallbackEn);
}

const KNOWN_ROUTES = [
  '/', '/platform', '/features', '/studios', '/chat', '/download',
  '/updates', '/pricing', '/help', '/support', '/login', '/register',
  '/account', '/workspace', '/owner',
];

function navigate(path) {
  const cleanPath = path.split('?')[0] || '/';
  state.route = cleanPath;
  state.is404 = !KNOWN_ROUTES.includes(cleanPath);
  state.mobileMenuOpen = false;
  if (window.location.pathname !== cleanPath) {
    window.history.pushState({}, '', cleanPath);
  }
  updatePageTitle();
  hydrateRouteData();
  renderApp();
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

function updatePageTitle() {
  const titles = {
    '/': tr('MALIK AI — المنصة الرسمية للذكاء الاصطناعي', 'MALIK AI — Official AI Platform'),
    '/platform': tr('المنصة — MALIK AI', 'Platform — MALIK AI'),
    '/features': tr('المميزات — MALIK AI', 'Features — MALIK AI'),
    '/studios': tr('استوديوهات الذكاء الاصطناعي — MALIK AI', 'AI Studios — MALIK AI'),
    '/chat': tr('المحادثة الذكية — MALIK AI', 'AI Chat — MALIK AI'),
    '/download': tr('تحميل التطبيق — MALIK AI', 'Download App — MALIK AI'),
    '/updates': tr('التحديثات — MALIK AI', 'Updates — MALIK AI'),
    '/pricing': tr('الباقات والعملات — MALIK AI', 'Pricing & Credits — MALIK AI'),
    '/help': tr('مركز المساعدة — MALIK AI', 'Help Center — MALIK AI'),
    '/support': tr('الدعم الفني — MALIK AI', 'Support — MALIK AI'),
    '/login': tr('تسجيل الدخول — MALIK AI', 'Sign In — MALIK AI'),
    '/register': tr('إنشاء حساب — MALIK AI', 'Create Account — MALIK AI'),
    '/account': tr('إدارة الحساب — MALIK AI', 'Account — MALIK AI'),
    '/workspace': tr('مساحة المشاريع — MALIK AI', 'Workspace — MALIK AI'),
    '/owner': tr('لوحة تحكم المالك — MALIK AI', 'Owner Control — MALIK AI'),
  };
  document.title = titles[state.route] || tr('404 — الصفحة غير موجودة | MALIK AI', '404 — Page Not Found | MALIK AI');
}

async function refreshGlobalState() {
  const [healthRes, metaRes] = await Promise.all([
    apiFetch('/api/health').catch(() => null),
    apiFetch('/api/public/meta').catch(() => null),
  ]);
  if (healthRes?.ok && healthRes.data) state.health = healthRes.data;
  if (metaRes?.ok && metaRes.data?.siteMeta) state.siteMeta = metaRes.data.siteMeta;
  renderApp();
}

async function hydrateRouteData() {
  if (state.route === '/chat' && state.token && !state.chat.loadedOnce) {
    state.chat.loadedOnce = true;
    const res = await apiFetch('/api/conversations');
    if (res.ok) {
      state.chat.conversations = res.data.conversations || [];
      if (!state.chat.activeId && state.chat.conversations.length > 0) {
        await loadConversationMessages(state.chat.conversations[0].id);
      }
      renderApp();
    }
  } else if (state.route === '/workspace' && state.token && !state.workspace.loadedOnce) {
    state.workspace.loadedOnce = true;
    await loadWorkspaceProjects();
  } else if (state.route === '/account' && state.token && !state.account.loadedOnce) {
    state.account.loadedOnce = true;
    await loadAccountData();
  } else if (state.route === '/support' && state.token && !state.support.loadedOnce) {
    state.support.loadedOnce = true;
    await loadSupportTickets();
  } else if (state.route === '/owner' && state.token && !state.owner.loadedOnce) {
    state.owner.loadedOnce = true;
    await loadOwnerDashboard();
  }
}

async function loadConversationMessages(convId) {
  state.chat.activeId = convId;
  state.chat.loading = true;
  renderApp();
  const res = await apiFetch(`/api/conversations/${encodeURIComponent(convId)}/messages`);
  state.chat.loading = false;
  if (res.ok) {
    state.chat.messages = (res.data.messages || []).sort((a, b) =>
      String(a.timestamp || '').localeCompare(String(b.timestamp || ''))
    );
  } else {
    state.chat.errorMsg = localizedApiError(res.data, 'تعذر تحميل الرسائل.', 'Failed to load messages.');
  }
  renderApp();
}

async function loadWorkspaceProjects() {
  state.workspace.loading = true;
  renderApp();
  const res = await apiFetch('/api/workspace');
  state.workspace.loading = false;
  if (res.ok) {
    state.workspace.projects = res.data.projects || [];
    state.workspace.errorMsg = '';
  } else {
    state.workspace.errorMsg = localizedApiError(res.data, 'تعذر تحميل المشاريع.', 'Failed to load projects.');
  }
  renderApp();
}

async function loadAccountData() {
  state.account.loading = true;
  renderApp();
  const res = await apiFetch('/api/account/me');
  state.account.loading = false;
  if (res.ok) {
    state.account.profile = res.data.profile;
    state.account.transactions = res.data.transactions || [];
    if (res.data.user) {
      saveSession(state.token, res.data.user);
    }
    state.account.errorMsg = '';
  } else {
    state.account.errorMsg = localizedApiError(res.data, 'تعذر تحميل بيانات الحساب.', 'Failed to load account.');
  }
  renderApp();
}

async function loadSupportTickets() {
  state.support.loading = true;
  renderApp();
  const res = await apiFetch('/api/support');
  state.support.loading = false;
  if (res.ok) {
    state.support.tickets = res.data.tickets || [];
  } else {
    state.support.errorMsg = localizedApiError(res.data, 'تعذر تحميل التذاكر.', 'Failed to load tickets.');
  }
  renderApp();
}

async function loadOwnerDashboard() {
  state.owner.loading = true;
  state.owner.errorMsg = '';
  renderApp();
  const res = await apiFetch('/api/owner/dashboard');
  state.owner.loading = false;
  if (res.ok) {
    state.owner.dashboard = res.data;
  } else {
    state.owner.dashboard = null;
    state.owner.errorMsg = localizedApiError(res.data, 'غير مصرح بالوصول.', 'Access denied.');
  }
  renderApp();
}

/* ---------------- NAVBAR & FOOTER ---------------- */

function renderNavbar() {
  const navItems = [
    { path: '/', label: t(state.lang, 'navHome') },
    { path: '/features', label: t(state.lang, 'navFeatures') },
    { path: '/studios', label: t(state.lang, 'navStudios') },
    { path: '/chat', label: t(state.lang, 'navChat') },
    { path: '/download', label: t(state.lang, 'navDownload') },
    { path: '/updates', label: t(state.lang, 'navUpdates') },
    { path: '/pricing', label: t(state.lang, 'navPricing') },
    { path: '/help', label: t(state.lang, 'navHelp') },
  ];

  return `
  <header class="navbar">
    <div class="container nav-inner">
      <a href="/" data-nav="/" class="brand">
        <img src="/assets/malik-ai-logo.svg" alt="MALIK AI Logo" />
        <span>
          <span>MALIK AI</span>
          <span class="brand-sub">${escapeHtml(t(state.lang, 'brandSub'))}</span>
        </span>
      </a>

      <nav class="nav-links ${state.mobileMenuOpen ? 'open' : ''}" aria-label="Primary">
        ${navItems
          .map(
            (item) => `<a href="${item.path}" data-nav="${item.path}" class="nav-link ${
              state.route === item.path ? 'active' : ''
            }">${escapeHtml(item.label)}</a>`
          )
          .join('')}
        ${
          state.user?.isOwner
            ? `<a href="/owner" data-nav="/owner" class="nav-link ${
                state.route === '/owner' ? 'active' : ''
              }" style="color:var(--amber)">${escapeHtml(t(state.lang, 'navOwner'))}</a>`
            : ''
        }
      </nav>

      <div class="nav-actions">
        <button type="button" class="icon-btn" data-action="toggle-lang" aria-label="Toggle Language">
          ${state.lang === 'ar' ? 'EN' : 'AR'}
        </button>
        <button type="button" class="icon-btn" data-action="toggle-theme" aria-label="Toggle Theme">
          ${state.theme === 'dark' ? '☀' : '🌙'}
        </button>
        ${
          state.token
            ? `<a href="/account" data-nav="/account" class="btn btn-secondary">${escapeHtml(
                state.user?.displayName?.split(' ')[0] || t(state.lang, 'navAccount')
              )}</a>`
            : `<a href="/login" data-nav="/login" class="btn btn-secondary">${escapeHtml(
                t(state.lang, 'navLogin')
              )}</a>`
        }
        <a href="/chat" data-nav="/chat" class="btn btn-primary">${escapeHtml(t(state.lang, 'ctaStart'))}</a>
        <button type="button" class="icon-btn menu-toggle" data-action="toggle-menu" aria-label="Menu">☰</button>
      </div>
    </div>
  </header>`;
}

function renderAnnouncementBanner() {
  const ann = state.lang === 'ar' ? state.siteMeta?.announcementAr : state.siteMeta?.announcementEn;
  if (!ann) return '';
  return `<div class="container" style="padding-top:14px;">
    <div class="alert alert-info" style="margin-bottom:0;">
      <strong>${tr('إعلان المنصة:', 'Announcement:')}</strong> ${escapeHtml(ann)}
    </div>
  </div>`;
}

function renderFooter() {
  const aiReady = state.health?.services?.aiBackendConfigured;
  const authReady = state.health?.services?.firebaseAuthConfigured;
  return `
  <footer class="footer">
    <div class="container">
      <div class="grid-3">
        <div>
          <strong style="color:var(--text);font-size:18px;">MALIK AI — OFFICIAL PLATFORM</strong>
          <p style="margin:6px 0;">${escapeHtml(t(state.lang, 'brandSub'))}</p>
          <p>${escapeHtml(t(state.lang, 'footerRights'))}</p>
        </div>
        <div>
          <strong style="color:var(--text);">${tr('روابط المنصة', 'Platform Links')}</strong>
          <div style="display:flex;flex-wrap:wrap;gap:12px;margin-top:8px;">
            <a href="/platform" data-nav="/platform">${escapeHtml(t(state.lang, 'navPlatform'))}</a>
            <a href="/workspace" data-nav="/workspace">${escapeHtml(t(state.lang, 'navWorkspace'))}</a>
            <a href="/support" data-nav="/support">${tr('الدعم الفني', 'Support')}</a>
            <a href="/download" data-nav="/download">${escapeHtml(t(state.lang, 'navDownload'))}</a>
            <a href="/sitemap.xml" target="_blank" rel="noopener">Sitemap</a>
          </div>
        </div>
        <div>
          <strong style="color:var(--text);">${tr('حالة الربط الحي للخادم', 'Live Backend Status')}</strong>
          <div style="display:flex;flex-wrap:wrap;gap:8px;margin-top:8px;">
            <span class="status-pill">${aiReady ? '● AI Live' : '○ AI Setup Required'}</span>
            <span class="status-pill">${authReady ? '● Auth Live' : '○ Auth Key Required'}</span>
            <span class="status-pill">v${escapeHtml(state.siteMeta?.latestVersion || '1.0.0')}</span>
          </div>
        </div>
      </div>
    </div>
  </footer>`;
}

/* ---------------- PAGE VIEWS ---------------- */

function renderHomePage() {
  const heroTitle =
    state.lang === 'ar'
      ? state.siteMeta?.heroTitleAr || 'MALIK AI — عالمك الإبداعي في منصة واحدة'
      : state.siteMeta?.heroTitleEn || 'Your AI. Your Creative World.';
  const heroSub =
    state.lang === 'ar'
      ? state.siteMeta?.heroSubtitleAr ||
        'مساعد ذكاء اصطناعي واحد يجمع المحادثة والبرمجة والإبداع وصناعة المحتوى والمشاريع في منصة واحدة.'
      : state.siteMeta?.heroSubtitleEn ||
        'One unified AI workspace for chat, coding, creative studios, and real-time Android app sync.';

  const creationCards = [
    {
      icon: '💬',
      title: tr('المحادثة الذكية', 'AI Chat'),
      desc: tr('توليد النصوص، تحليل الملفات والصور، وكتابة الأكواد مع مزامنة فورية.', 'Markdown, code syntax, vision upload, and cross-device chat sync.'),
      to: '/chat',
    },
    {
      icon: '🖼️',
      title: tr('استوديو الصور', 'Image Studio'),
      desc: tr('تصميم مفاهيم فنية وموجهات إبداعية مخصصة لهويتك.', 'Generate rich visual prompts and art concepts.'),
      to: '/studios',
    },
    {
      icon: '🎬',
      title: tr('استوديو الفيديو', 'Video Studio'),
      desc: tr('كتابة السيناريوهات وتخطيط المشاهد والمحتوى المرئي.', 'Scene storyboards, video scripts, and creative direction.'),
      to: '/studios',
    },
    {
      icon: '🎵',
      title: tr('استوديو الموسيقى', 'Music Studio'),
      desc: tr('تأليف الكلمات والهيكلة الصوتية والأنماط الموسيقية.', 'Lyrics composition, tempo layouts, and audio concepts.'),
      to: '/studios',
    },
    {
      icon: '🎮',
      title: tr('أدوات الألعاب وRoblox', 'Game & Roblox Tools'),
      desc: tr('تصميم أنظمة اللعب وسكربتات Luau وبيئات التطوير.', 'Game design docs, Luau scripts, and system architectures.'),
      to: '/studios',
    },
    {
      icon: '🧩',
      title: tr('مساحة المشاريع', 'AI Workspace'),
      desc: tr('حفظ المشاريع والملفات وتصديرها ومزامنتها مع تطبيق Android.', 'Organize, export, and sync projects directly with Android.'),
      to: '/workspace',
    },
  ];

  const whyCards = [
    {
      title: tr('هوية موحدة بدون تعقيد', 'Unified Identity'),
      desc: tr('تجربة متماسكة تحت علامة MALIK AI دون إرباك المستخدم بتعدد الأنظمة الخلفية.', 'One cohesive MALIK AI experience across web and mobile.'),
    },
    {
      title: tr('مزامنة سحابية مع التطبيق', 'Shared Cloud Sync'),
      desc: tr('حسابك، رصيد العملات، المحادثات، والمشاريع مترابطة عبر نفس قاعدة بيانات Firebase.', 'Your account, credits, chats, and projects share one Firebase database.'),
    },
    {
      title: tr('نظام حماية ومراقبة ذاتية', 'MALIK AUTO SYSTEM'),
      desc: tr('مراقبة الاستجابة، التبديل التلقائي للمحركات، وعزل مفاتيح API على الخادم.', 'Latency tracking, failover routing, and strict server-side key isolation.'),
    },
  ];

  return `
  <section class="container hero">
    <div>
      <span class="badge">MALIK AI — OFFICIAL PLATFORM</span>
      <h1><span class="gradient-text">${escapeHtml(heroTitle)}</span></h1>
      <p style="font-size:18px;color:var(--text-muted);margin-bottom:24px;">${escapeHtml(heroSub)}</p>
      <div style="display:flex;flex-wrap:wrap;gap:12px;">
        <a href="/chat" data-nav="/chat" class="btn btn-primary">${escapeHtml(t(state.lang, 'ctaTry'))}</a>
        <a href="/download" data-nav="/download" class="btn btn-secondary">${escapeHtml(t(state.lang, 'ctaDownload'))}</a>
        <a href="/studios" data-nav="/studios" class="btn btn-amber">${escapeHtml(t(state.lang, 'navStudios'))}</a>
      </div>
    </div>
    <div class="card">
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px;">
        <strong>${tr('معاينة المنصة الموحدة', 'Unified Platform Preview')}</strong>
        <span class="status-pill">${tr('متزامن مع Android', 'Android Synced')}</span>
      </div>
      <div style="background:var(--bg);border:1px solid var(--border);border-radius:14px;padding:16px;">
        <div style="color:var(--cyan);font-size:13px;font-weight:700;">MALIK AI CORE</div>
        <p style="margin:8px 0;font-size:14px;">${tr('• محادثة ذكية + قراءة الصور والملفات', '• AI Chat + Vision & Document Analysis')}</p>
        <p style="margin:8px 0;font-size:14px;">${tr('• 7 استوديوهات إبداعية وهندسية مترابطة', '• 7 Integrated Creative & Coding Studios')}</p>
        <p style="margin:8px 0;font-size:14px;">${tr('• نظام مراقبة وإصلاح ذاتي MALIK AUTO SYSTEM', '• Autonomous Self-Healing Telemetry')}</p>
        <p style="margin:8px 0 0;font-size:13px;color:var(--amber);">
          ${tr('الحالة:', 'Status:')} ${
            state.siteMeta?.apkAvailable
              ? tr('نسخة Android الرسمية متاحة للتحميل', 'Official Android APK Available')
              : tr('نسخة Android المباشرة قيد التحضير (COMING SOON)', 'Direct Android APK Coming Soon')
          }
        </p>
      </div>
    </div>
  </section>

  <section class="container section">
    <h2 style="margin-bottom:18px;">${escapeHtml(t(state.lang, 'whatCanYouCreate'))}</h2>
    <div class="grid-3">
      ${creationCards
        .map(
          (c) => `
        <a href="${c.to}" data-nav="${c.to}" class="card">
          <div style="font-size:28px;margin-bottom:8px;">${c.icon}</div>
          <h3 style="margin:0 0 6px;">${escapeHtml(c.title)}</h3>
          <p style="margin:0;color:var(--text-muted);font-size:14px;">${escapeHtml(c.desc)}</p>
        </a>`
        )
        .join('')}
    </div>
  </section>

  <section class="container section">
    <h2 style="margin-bottom:18px;">${escapeHtml(t(state.lang, 'whyMalikAi'))}</h2>
    <div class="grid-3">
      ${whyCards
        .map(
          (w) => `
        <div class="card">
          <h3 style="margin:0 0 8px;color:var(--cyan);">${escapeHtml(w.title)}</h3>
          <p style="margin:0;color:var(--text-muted);font-size:14px;">${escapeHtml(w.desc)}</p>
        </div>`
        )
        .join('')}
    </div>
  </section>`;
}

function renderPlatformPage() {
  return `
  <section class="container section">
    <span class="badge">MALIK AI ARCHITECTURE</span>
    <h1 style="margin:12px 0;">${tr('بنية منصة MALIK AI الموحدة', 'Unified MALIK AI Platform Architecture')}</h1>
    <p style="color:var(--text-muted);max-width:780px;">
      ${tr(
        'تم تصميم MALIK AI كمنصة متكاملة تربط تطبيق Android بالموقع الرسمي عبر خادم آمن وقاعدة بيانات Firebase مشتركة، مع إخفاء تعقيدات المزودين عن المستخدم وتوفير تجربة واحدة متماسكة.',
        'MALIK AI unifies Android and Web under one architecture, routing all requests through secure backend endpoints and shared Firebase collections without exposing underlying model plumbing.'
      )}
    </p>
    <div class="grid-2" style="margin-top:24px;">
      <div class="card">
        <h3>${tr('ماذا يقدم الموقع والتطبيق معاً؟', 'Unified Cross-Device Capabilities')}</h3>
        <ul>
          <li>${tr('حساب واحد ورصيد عملات متزامن لحظياً.', 'Single account and live synchronized credit ledger.')}</li>
          <li>${tr('حفظ المحادثات والمشاريع والعودة إليها من أي جهاز.', 'Seamless conversation and workspace project continuity.')}</li>
          <li>${tr('عزل كامل لمفاتيح API على الخادم مع Rate Limiting وCSP.', 'Zero client-side API keys, strict CSP, and rate limiting.')}</li>
          <li>${tr('تحقق خادمي صارم لصلاحيات المالك.', 'Strict server-side Owner verification.')}</li>
        </ul>
      </div>
      <div class="card">
        <h3>${tr('نظام MALIK AUTO SYSTEM', 'MALIK AUTO SYSTEM Diagnostics')}</h3>
        <p style="color:var(--text-muted);">
          ${tr(
            'يراقب الموقع والتطبيق زمن الاستجابة والأخطاء الحرجة وتبديل المحركات الاحتياطي مع سجل تشخيصي متاح للمالك فقط.',
            'Continuously monitors endpoint latency, fatal failures, memory footprint, and model failover for the Owner Control Center.'
          )}
        </p>
        <div style="display:flex;gap:10px;margin-top:14px;">
          <a href="/studios" data-nav="/studios" class="btn btn-primary">${tr('استكشف الاستوديوهات', 'Explore Studios')}</a>
          <a href="/chat" data-nav="/chat" class="btn btn-secondary">${tr('افتح المحادثة', 'Open Chat')}</a>
        </div>
      </div>
    </div>
  </section>`;
}

function renderFeaturesPage() {
  const feats = [
    [tr('محادثة غنية بالملفات والصور', 'Multimodal AI Chat'), tr('دعم تحليل الصور والنصوص البرمجية مع عرض Markdown وجداول ونسخ الكود.', 'Analyze images and source code with Markdown tables and one-click code copy.')],
    [tr('استوديوهات متخصصة', '7 Dedicated Studios'), tr('الصور، الفيديو، الموسيقى، الألعاب، Roblox، التصميم، ومساحة العمل.', 'Image, Video, Music, Game, Roblox, Design, and AI Workspace.')],
    [tr('مزامنة كاملة مع تطبيق Android', 'Real-Time Android Sync'), tr('أي مشروع أو محادثة أو تذكرة دعم تنشئها هنا مرتبطة بحسابك في التطبيق.', 'Every chat, project, and ticket syncs with your Android account.')],
    [tr('ثنائي اللغة RTL / LTR', 'Bilingual RTL & LTR'), tr('تحويل فوري بين العربية والإنجليزية مع حفظ تفضيل المظهر الليلي والنهاري.', 'Instant Arabic RTL and English LTR switching with dark/light persistence.')],
  ];
  return `
  <section class="container section">
    <span class="badge">FEATURES</span>
    <h1 style="margin:12px 0;">${tr('مميزات منصة MALIK AI', 'Platform Features')}</h1>
    <div class="grid-2" style="margin-top:20px;">
      ${feats
        .map(
          ([title, desc]) => `
        <div class="card">
          <h3 style="margin-top:0;color:var(--cyan);">${escapeHtml(title)}</h3>
          <p style="margin-bottom:0;color:var(--text-muted);">${escapeHtml(desc)}</p>
        </div>`
        )
        .join('')}
    </div>
  </section>`;
}

function renderStudiosPage() {
  const meta = state.siteMeta || {};
  const studios = [
    { id: 'image', label: tr('الصور', 'Image'), enabled: meta.imageStudioEnabled !== false, cost: meta.imageCost ?? 5 },
    { id: 'video', label: tr('الفيديو', 'Video'), enabled: meta.videoStudioEnabled !== false, cost: meta.videoCost ?? 15 },
    { id: 'music', label: tr('الموسيقى', 'Music'), enabled: meta.musicStudioEnabled !== false, cost: meta.musicCost ?? 8 },
    { id: 'game', label: tr('الألعاب', 'Game'), enabled: meta.gameStudioEnabled !== false, cost: meta.gameCost ?? 12 },
    { id: 'roblox', label: 'Roblox', enabled: meta.robloxStudioEnabled !== false, cost: meta.robloxCost ?? 12 },
    { id: 'design', label: tr('التصميم', 'Design'), enabled: meta.designStudioEnabled !== false, cost: meta.imageCost ?? 5 },
    { id: 'workspace', label: tr('مساحة العمل', 'Workspace'), enabled: true, cost: meta.chatCost ?? 1 },
  ];
  const current = studios.find((s) => s.id === state.studio.activeTab) || studios[0];

  return `
  <section class="container section">
    <span class="badge">MALIK AI STUDIOS</span>
    <h1 style="margin:12px 0;">${tr('استوديوهات الذكاء الاصطناعي', 'AI Creative Studios')}</h1>

    ${
      !state.token
        ? `<div class="alert alert-warn">
            ${tr('سجّل الدخول لتشغيل الاستوديوهات وحفظ المخرجات في مساحة مشاريعك.', 'Sign in to run AI Studios and save outputs directly to your Workspace.')}
            <a href="/login" data-nav="/login" style="text-decoration:underline;margin-inline-start:8px;">${tr('تسجيل الدخول', 'Sign In')}</a>
          </div>`
        : ''
    }

    <div style="display:flex;flex-wrap:wrap;gap:8px;margin-bottom:20px;">
      ${studios
        .map(
          (s) => `<button type="button" class="btn ${
            s.id === current.id ? 'btn-primary' : 'btn-secondary'
          }" data-action="studio-tab" data-studio="${s.id}">
            ${escapeHtml(s.label)} (${s.cost} CR)
          </button>`
        )
        .join('')}
    </div>

    <div class="card">
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px;">
        <h2 style="margin:0;">${escapeHtml(current.label)} Studio</h2>
        <span class="status-pill">${current.enabled ? tr('مفعل', 'Enabled') : tr('معطل مؤقتاً', 'Paused by Owner')}</span>
      </div>

      ${state.studio.errorMsg ? `<div class="alert alert-err">${escapeHtml(state.studio.errorMsg)}</div>` : ''}
      ${state.studio.saveStatus ? `<div class="alert alert-ok">${escapeHtml(state.studio.saveStatus)}</div>` : ''}

      <form id="studio-form">
        <div class="field-group">
          <label class="field-label" for="studio-prompt">${tr('وصف المشروع أو العمل المطلوب', 'Creative / Technical Prompt')}</label>
          <textarea id="studio-prompt" class="textarea" rows="4" placeholder="${tr(
            'اكتب تفاصيل المشهد، نظام اللعبة، أو التصميم الذي تريد توليده...',
            'Describe the visual concept, script, music structure, or system you want to generate...'
          )}">${escapeHtml(state.studio.prompt)}</textarea>
        </div>
        <div style="display:flex;flex-wrap:wrap;gap:10px;">
          <button type="submit" class="btn btn-primary" ${state.studio.loading || !current.enabled ? 'disabled' : ''}>
            ${state.studio.loading ? tr('جارٍ التوليد...', 'Generating...') : tr('إنشاء عبر الخادم', 'Generate via Server')}
          </button>
          ${
            state.studio.output
              ? `<button type="button" class="btn btn-secondary" data-action="save-studio-project">${tr(
                  'حفظ في مساحة المشاريع',
                  'Save to Workspace'
                )}</button>`
              : ''
          }
        </div>
      </form>

      ${
        state.studio.output
          ? `<div style="margin-top:20px;padding-top:16px;border-top:1px solid var(--border);" class="md-content">
              ${renderSafeMarkdown(state.studio.output)}
            </div>`
          : ''
      }
    </div>
  </section>`;
}

function renderChatPage() {
  const q = state.chat.search.trim().toLowerCase();
  const filteredConvs = (state.chat.conversations || []).filter((c) =>
    !q || String(c.title || '').toLowerCase().includes(q)
  );

  return `
  <section class="container section" style="padding-top:26px;">
    <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:12px;margin-bottom:16px;">
      <div>
        <h1 style="margin:0;">${tr('محادثة MALIK AI من المتصفح', 'MALIK AI Web Chat')}</h1>
        <span style="font-size:13px;color:var(--text-muted);">${tr(
          'محادثات متزامنة مع حسابك في تطبيق Android — بدون عرض أي مفاتيح API في المتصفح.',
          'Synced with your Android account — all AI calls proxied securely on the server.'
        )}</span>
      </div>
      <div style="display:flex;gap:8px;">
        <button type="button" class="btn btn-primary" data-action="new-chat">+ ${tr('محادثة جديدة', 'New Chat')}</button>
      </div>
    </div>

    ${
      !state.token
        ? `<div class="alert alert-warn">
            ${tr('يجب تسجيل الدخول لاستخدام المحادثة السحابية ومزامنتها مع التطبيق.', 'Please sign in to send messages and sync conversations.')}
            <a href="/login" data-nav="/login" style="text-decoration:underline;margin-inline-start:8px;">${tr('تسجيل الدخول', 'Sign In')}</a>
          </div>`
        : ''
    }
    ${state.chat.errorMsg ? `<div class="alert alert-err">${escapeHtml(state.chat.errorMsg)}</div>` : ''}

    <div class="chat-shell">
      <aside class="card" style="padding:14px;">
        <input id="chat-search" class="input" type="search" value="${escapeHtml(state.chat.search)}" placeholder="${tr(
          'بحث في المحادثات...',
          'Search chats...'
        )}" style="margin-bottom:10px;" />
        <div style="display:flex;flex-direction:column;gap:8px;max-height:55vh;overflow-y:auto;">
          ${
            filteredConvs.length === 0
              ? `<p style="color:var(--text-muted);font-size:13px;">${tr('لا توجد محادثات بعد.', 'No conversations yet.')}</p>`
              : filteredConvs
                  .map(
                    (c) => `
                <div style="padding:10px;border-radius:10px;border:1px solid ${
                  c.id === state.chat.activeId ? 'var(--cyan)' : 'var(--border)'
                };background:var(--surface-2);">
                  <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">
                    <button type="button" data-action="select-conv" data-conv-id="${escapeHtml(
                      c.id
                    )}" style="background:none;border:none;color:var(--text);font-weight:700;cursor:pointer;text-align:start;flex:1;">
                      ${escapeHtml(c.title || 'محادثة')}
                    </button>
                    <button type="button" data-action="rename-conv" data-conv-id="${escapeHtml(c.id)}" title="${tr('تعديل الاسم', 'Rename')}" style="background:none;border:none;color:var(--text-muted);cursor:pointer;">✎</button>
                    <button type="button" data-action="delete-conv" data-conv-id="${escapeHtml(c.id)}" title="${tr('حذف', 'Delete')}" style="background:none;border:none;color:var(--red);cursor:pointer;">🗑</button>
                  </div>
                </div>`
                  )
                  .join('')
          }
        </div>
      </aside>

      <div class="card" style="display:flex;flex-direction:column;gap:12px;">
        <div id="chat-messages-box" class="chat-messages">
          ${
            state.chat.messages.length === 0
              ? `<div style="text-align:center;color:var(--text-muted);margin:auto;padding:36px;">
                  <h3>${tr('ابدأ محادثة جديدة مع MALIK AI', 'Start a new conversation with MALIK AI')}</h3>
                  <p>${tr('يدعم كتابة الأكواد، الجداول، تحليل الصور، وملفات النص.', 'Supports code blocks, tables, image analysis, and text documents.')}</p>
                </div>`
              : state.chat.messages
                  .map(
                    (m, idx) => `
                  <div class="msg-bubble ${m.role === 'user' ? 'msg-user' : 'msg-model'}">
                    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px;font-size:12px;color:var(--text-muted);">
                      <strong>${m.role === 'user' ? tr('أنت', 'You') : 'MALIK AI'}</strong>
                      <div style="display:flex;gap:8px;">
                        <button type="button" data-action="copy-msg" data-msg-idx="${idx}" style="background:none;border:none;color:var(--cyan);cursor:pointer;font-size:12px;">${tr('نسخ', 'Copy')}</button>
                        ${
                          m.role === 'user'
                            ? `<button type="button" data-action="edit-msg" data-msg-idx="${idx}" style="background:none;border:none;color:var(--amber);cursor:pointer;font-size:12px;">${tr('تعديل', 'Edit')}</button>`
                            : `<button type="button" data-action="regen-msg" data-msg-idx="${idx}" style="background:none;border:none;color:var(--emerald);cursor:pointer;font-size:12px;">${tr('إعادة توليد', 'Regenerate')}</button>`
                        }
                      </div>
                    </div>
                    <div class="md-content">${
                      m.role === 'model' ? renderSafeMarkdown(m.content) : `<p style="margin:0;white-space:pre-wrap;">${escapeHtml(m.content)}</p>`
                    }</div>
                  </div>`
                  )
                  .join('')
          }
        </div>

        ${
          state.chat.attachmentName
            ? `<div class="alert alert-info" style="margin:0;display:flex;justify-content:space-between;align-items:center;">
                <span>📎 ${escapeHtml(state.chat.attachmentName)}</span>
                <button type="button" data-action="clear-attachment" class="btn btn-secondary" style="min-height:32px;padding:4px 10px;">✕</button>
              </div>`
            : ''
        }

        <form id="chat-form" style="display:flex;flex-direction:column;gap:10px;">
          <textarea id="chat-input" class="textarea" rows="3" placeholder="${tr(
            'اكتب سؤالك أو الصق الكود هنا...',
            'Ask MALIK AI anything or paste code...'
          )}">${escapeHtml(state.chat.input)}</textarea>
          <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px;">
            <label class="btn btn-secondary" style="cursor:pointer;">
              📎 ${tr('إرفاق صورة أو ملف', 'Attach Image / File')}
              <input id="chat-file-input" type="file" accept="image/*,.txt,.md,.json,.kt,.js,.ts,.py" hidden />
            </label>
            <div style="display:flex;gap:8px;">
              ${
                state.chat.loading
                  ? `<button type="button" data-action="stop-chat" class="btn btn-danger">${tr('إيقاف التوليد', 'Stop')}</button>`
                  : ''
              }
              <button type="submit" class="btn btn-primary" ${state.chat.loading ? 'disabled' : ''}>
                ${state.chat.loading ? tr('جارٍ الرد...', 'Thinking...') : tr('إرسال', 'Send')}
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>
  </section>`;
}

function renderDownloadPage() {
  const meta = state.siteMeta || {};
  const available = Boolean(meta.apkAvailable && meta.apkDownloadUrl);
  return `
  <section class="container section">
    <span class="badge">ANDROID DOWNLOAD PORTAL</span>
    <h1 style="margin:12px 0;">${tr('تحميل تطبيق MALIK AI لنظام Android', 'Download MALIK AI for Android')}</h1>

    <div class="grid-2" style="margin-top:20px;">
      <div class="card">
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:14px;">
          <h2 style="margin:0;">MALIK AI APK</h2>
          <span class="status-pill">${available ? tr('متاح رسمياً', 'Official Release Ready') : escapeHtml(t(state.lang, 'comingSoonBadge'))}</span>
        </div>
        <p style="color:var(--text-muted);">
          <strong>${tr('رقم الإصدار:', 'Version:')}</strong> ${escapeHtml(meta.latestVersion || '1.0.0')}<br/>
          <strong>${tr('حجم الملف:', 'File Size:')}</strong> ${escapeHtml(meta.apkSize || '—')}<br/>
          <strong>${tr('تاريخ الإصدار:', 'Release Date:')}</strong> ${escapeHtml(meta.apkReleaseDate || 'COMING SOON')}<br/>
          <strong>${tr('التوافق:', 'Compatibility:')}</strong> Android 8.0+ (API 26+)
        </p>

        ${
          available
            ? `<a href="${escapeHtml(meta.apkDownloadUrl)}" class="btn btn-primary" download>${tr(
                'تحميل حزمة APK الرسمية',
                'Download Official APK'
              )}</a>`
            : `<div class="alert alert-warn" style="margin-top:12px;">
                ${tr(
                  'حزمة APK الموقّعة ليست منشورة للتحميل المباشر بعد. لا نعرض روابط وهمية — فور رفع النسخة من لوحة المالك أو نشرها على Google Play سيُفعّل زر التحميل تلقائياً.',
                  'The signed APK is not published yet (COMING SOON). No placeholder links are shown until the verified release is uploaded or linked from the Owner Panel.'
                )}
              </div>
              <button type="button" class="btn btn-secondary" disabled>${tr('COMING SOON — قريباً', 'COMING SOON')}</button>`
        }
      </div>

      <div class="card">
        <h3>${tr('تعليمات التثبيت والأمان', 'Installation & Security Guide')}</h3>
        <ol style="color:var(--text-muted);padding-inline-start:20px;">
          <li>${tr('قم بتحميل التطبيق فقط من هذا الموقع الرسمي أو من متجر Google Play المعتمد.', 'Download ONLY from this official portal or Google Play.')}</li>
          <li>${tr('عند تثبيت APK خارج المتجر، فعّل خيار السماح من هذا المصدر في إعدادات Android ثم أعد تعطيله.', 'When sideloading, temporarily allow installation from this browser, then turn it off.')}</li>
          <li>${tr('استخدم نفس البريد الإلكتروني وكلمة المرور لمزامنة محادثاتك ومشاريعك تلقائياً.', 'Sign in with the same email to sync all chats and projects.')}</li>
        </ol>
      </div>
    </div>
  </section>`;
}

function renderUpdatesPage() {
  const meta = state.siteMeta || {};
  return `
  <section class="container section">
    <span class="badge">MALIK UPDATES</span>
    <h1 style="margin:12px 0;">${tr('مركز التحديثات وسجل الإصدارات', 'Updates & Release Notes')}</h1>
    <div class="card" style="margin-top:18px;">
      <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:10px;">
        <h2 style="margin:0;">${tr('الإصدار الحالي:', 'Latest Version:')} v${escapeHtml(meta.latestVersion || '1.0.0')}</h2>
        <span class="status-pill">${escapeHtml(meta.source || 'live')}</span>
      </div>
      <div class="grid-3" style="margin-top:18px;">
        <div class="card" style="background:var(--surface-2);">
          <h4 style="margin-top:0;color:var(--cyan);">${tr('الميزات الجديدة', 'New Features')}</h4>
          <p style="margin:0;white-space:pre-line;font-size:14px;">${escapeHtml(meta.updateFeatures || '—')}</p>
        </div>
        <div class="card" style="background:var(--surface-2);">
          <h4 style="margin-top:0;color:var(--emerald);">${tr('إصلاحات الأخطاء', 'Bug Fixes')}</h4>
          <p style="margin:0;white-space:pre-line;font-size:14px;">${escapeHtml(meta.updateFixes || '—')}</p>
        </div>
        <div class="card" style="background:var(--surface-2);">
          <h4 style="margin-top:0;color:var(--amber);">${tr('تحسينات الأداء', 'Performance')}</h4>
          <p style="margin:0;white-space:pre-line;font-size:14px;">${escapeHtml(meta.updatePerfImprovements || '—')}</p>
        </div>
      </div>
    </div>
  </section>`;
}

function renderPricingPage() {
  const m = state.siteMeta || {};
  const plans = [
    { name: 'FREE', price: tr('مجاني', 'Free'), desc: tr('25 عملة ترحيبية + وصول للمحادثة والمشاريع الأساسية.', '25 starter credits + core AI Chat & Workspace.') },
    { name: 'PLUS', price: tr('تفعيل عبر التطبيق/المالك', 'App / Owner Managed'), desc: tr('حصة موسعة للاستوديوهات والمحادثات اليومية.', 'Expanded monthly studio quota and higher limits.') },
    { name: 'PRO', price: tr('تفعيل عبر التطبيق/المالك', 'App / Owner Managed'), desc: tr('أولوية المعالجة + جميع الاستوديوهات الإبداعية والهندسية.', 'Priority generation + full creative studio access.') },
    { name: 'ULTRA', price: tr('تفعيل عبر التطبيق/المالك', 'App / Owner Managed'), desc: tr('أعلى سعة مشاريع، دعم مباشر، وتكامل متقدم.', 'Maximum project quota, priority support & diagnostics.') },
  ];
  return `
  <section class="container section">
    <span class="badge">PLANS & LIVE CREDITS</span>
    <h1 style="margin:12px 0;">${tr('الباقات وجدول العملات الفعلي', 'Plans & Live Credit Costs')}</h1>
    <div class="alert alert-info">
      ${tr(
        'الترقية والدفع لا يعالجان ببطاقات وهمية على الويب؛ الرصيد مرتبط فعلياً بحسابك المشترك مع تطبيق Android.',
        'We do not fake payment gateways: plans and credit balances sync directly with your shared Android account.'
      )}
    </div>

    <div class="grid-4" style="margin-top:18px;">
      ${plans
        .map(
          (p) => `
        <div class="card">
          <h3 style="margin-top:0;color:var(--cyan);">${p.name}</h3>
          <p style="font-weight:800;">${escapeHtml(p.price)}</p>
          <p style="color:var(--text-muted);font-size:14px;">${escapeHtml(p.desc)}</p>
          <a href="${state.token ? '/account' : '/register'}" data-nav="${state.token ? '/account' : '/register'}" class="btn btn-secondary" style="width:100%;">
            ${state.token ? tr('عرض رصيدي', 'View My Credits') : tr('ابدأ الآن', 'Get Started')}
          </a>
        </div>`
        )
        .join('')}
    </div>

    <div class="card" style="margin-top:22px;">
      <h3 style="margin-top:0;">${tr('تكلفة الاستخدام الحقيقية من قاعدة البيانات', 'Live Credit Schedule')}</h3>
      <div class="grid-3">
        <div><strong>AI Chat:</strong> ${m.chatCost ?? 1} CR</div>
        <div><strong>Image / Design Studio:</strong> ${m.imageCost ?? 5} CR</div>
        <div><strong>Music Studio:</strong> ${m.musicCost ?? 8} CR</div>
        <div><strong>Game Studio:</strong> ${m.gameCost ?? 12} CR</div>
        <div><strong>Roblox Studio:</strong> ${m.robloxCost ?? 12} CR</div>
        <div><strong>Video Studio:</strong> ${m.videoCost ?? 15} CR</div>
      </div>
    </div>
  </section>`;
}

function renderHelpPage() {
  const faqs = [
    [tr('كيف أربط حسابي بين الموقع وتطبيق Android؟', 'How do I sync my account between Web and Android?'), tr('استخدم نفس البريد الإلكتروني في التسجيل أو الدخول، وسيقرأ الموقع والتطبيق نفس وثيقة الحساب في Firebase تلقائياً.', 'Sign in with the same email address on both Web and Android; both share the same Firebase project and database.')],
    [tr('لماذا يظهر زر التحميل بحالة COMING SOON؟', 'Why does Android Download show COMING SOON?'), tr('لضمان المصداقية، لا يُفعّل التحميل المباشر إلا بعد نشر ملف APK موقّع فعلياً أو إدخال رابط https رسمي من لوحة المالك.', 'To avoid fake links, direct download unlocks only once a signed APK or verified HTTPS release URL is published by the Owner.')],
    [tr('ماذا لو ظهرت رسالة إعداد الخادم غير مكتمل؟', 'What if a service reports configuration required?'), tr('يجب ضبط متغيرات البيئة FIREBASE_WEB_API_KEY وGEMINI_API_KEY على الخادم لتفعيل التنفيذ الحي من المتصفح.', 'Configure FIREBASE_WEB_API_KEY and GEMINI_API_KEY in the web server environment variables.')],
  ];
  return `
  <section class="container section">
    <span class="badge">HELP CENTER</span>
    <h1 style="margin:12px 0;">${tr('مركز المساعدة والأسئلة الشائعة', 'Help Center & FAQ')}</h1>
    <div style="display:flex;flex-direction:column;gap:14px;margin-top:20px;">
      ${faqs
        .map(
          ([q, a]) => `
        <div class="card">
          <h3 style="margin-top:0;">${escapeHtml(q)}</h3>
          <p style="margin-bottom:0;color:var(--text-muted);">${escapeHtml(a)}</p>
        </div>`
        )
        .join('')}
    </div>
    <div style="margin-top:20px;">
      <a href="/support" data-nav="/support" class="btn btn-primary">${tr('فتح تذكرة دعم فني', 'Open Support Ticket')}</a>
    </div>
  </section>`;
}

function renderSupportPage() {
  return `
  <section class="container section">
    <span class="badge">SUPPORT</span>
    <h1 style="margin:12px 0;">${tr('الدعم الفني وتذاكر المتابعة', 'Technical Support')}</h1>
    ${
      !state.token
        ? `<div class="alert alert-warn">
            ${tr('يرجى تسجيل الدخول لإرسال تذكرة دعم مرتبطة بحسابك ومتابعة الردود.', 'Sign in to submit and track support tickets.')}
            <a href="/login" data-nav="/login" style="text-decoration:underline;margin-inline-start:8px;">${tr('تسجيل الدخول', 'Sign In')}</a>
          </div>`
        : `<div class="grid-2">
            <div class="card">
              <h3>${tr('إرسال تذكرة جديدة', 'Submit a Ticket')}</h3>
              ${state.support.errorMsg ? `<div class="alert alert-err">${escapeHtml(state.support.errorMsg)}</div>` : ''}
              ${state.support.statusMsg ? `<div class="alert alert-ok">${escapeHtml(state.support.statusMsg)}</div>` : ''}
              <form id="support-form">
                <div class="field-group">
                  <label class="field-label" for="sup-subject">${tr('العنوان', 'Subject')}</label>
                  <input id="sup-subject" class="input" required maxlength="200" />
                </div>
                <div class="field-group">
                  <label class="field-label" for="sup-cat">${tr('القسم', 'Category')}</label>
                  <select id="sup-cat" class="select">
                    <option value="other">${tr('استفسار عام', 'General')}</option>
                    <option value="login">${tr('تسجيل الدخول والحساب', 'Login & Account')}</option>
                    <option value="chat">${tr('المحادثة أو الاستوديوهات', 'Chat & Studios')}</option>
                    <option value="download">${tr('التطبيق والتحديثات', 'App & Downloads')}</option>
                    <option value="bug">${tr('بلاغ خطأ تقني', 'Bug Report')}</option>
                  </select>
                </div>
                <div class="field-group">
                  <label class="field-label" for="sup-msg">${tr('التفاصيل', 'Message')}</label>
                  <textarea id="sup-msg" class="textarea" rows="4" required maxlength="5000"></textarea>
                </div>
                <button type="submit" class="btn btn-primary">${tr('إرسال التذكرة', 'Send Ticket')}</button>
              </form>
            </div>
            <div class="card">
              <h3>${tr('تذاكرك السابقة', 'Your Tickets')}</h3>
              ${
                state.support.tickets.length === 0
                  ? `<p style="color:var(--text-muted);">${tr('لا توجد تذاكر مرسلة بعد.', 'No tickets submitted yet.')}</p>`
                  : state.support.tickets
                      .map(
                        (tk) => `
                    <div style="padding:12px;border:1px solid var(--border);border-radius:12px;margin-bottom:10px;">
                      <div style="display:flex;justify-content:space-between;align-items:center;">
                        <strong>${escapeHtml(tk.subject)}</strong>
                        <span class="status-pill">${escapeHtml(tk.status || 'OPEN')}</span>
                      </div>
                      <p style="font-size:13px;color:var(--text-muted);margin:6px 0;">${escapeHtml(tk.message)}</p>
                      ${
                        tk.ownerReply
                          ? `<div class="alert alert-ok" style="margin:6px 0 0;"><strong>${tr('رد الإدارة:', 'Reply:')}</strong> ${escapeHtml(tk.ownerReply)}</div>`
                          : ''
                      }
                    </div>`
                      )
                      .join('')
              }
            </div>
          </div>`
    }
  </section>`;
}

function renderAuthPage(mode) {
  const isRegister = mode === 'register';
  return `
  <section class="container section" style="max-width:520px;">
    <div class="card">
      <span class="badge">${isRegister ? 'CREATE ACCOUNT' : 'SIGN IN'}</span>
      <h1 style="margin:12px 0;">${isRegister ? tr('إنشاء حساب MALIK AI', 'Create MALIK AI Account') : tr('تسجيل الدخول إلى MALIK AI', 'Sign In to MALIK AI')}</h1>
      ${
        state.authBanner.text
          ? `<div class="alert ${state.authBanner.type === 'ok' ? 'alert-ok' : 'alert-err'}">${escapeHtml(state.authBanner.text)}</div>`
          : ''
      }
      <form id="auth-form" data-auth-mode="${mode}">
        ${
          isRegister
            ? `<div class="field-group">
                <label class="field-label" for="auth-name">${tr('الاسم الظاهر', 'Display Name')}</label>
                <input id="auth-name" class="input" required maxlength="120" />
              </div>`
            : ''
        }
        <div class="field-group">
          <label class="field-label" for="auth-email">${tr('البريد الإلكتروني', 'Email Address')}</label>
          <input id="auth-email" type="email" class="input" required />
        </div>
        <div class="field-group">
          <label class="field-label" for="auth-pass">${tr('كلمة المرور', 'Password')}</label>
          <input id="auth-pass" type="password" class="input" required minlength="6" />
        </div>
        <button type="submit" class="btn btn-primary" style="width:100%;">
          ${isRegister ? tr('إنشاء الحساب', 'Create Account') : tr('دخول', 'Sign In')}
        </button>
      </form>
      <div style="display:flex;justify-content:space-between;align-items:center;margin-top:14px;font-size:13px;">
        <a href="${isRegister ? '/login' : '/register'}" data-nav="${isRegister ? '/login' : '/register'}" style="color:var(--cyan);">
          ${isRegister ? tr('لديك حساب بالفعل؟ سجّل الدخول', 'Already have an account? Sign in') : tr('حساب جديد؟ أنشئ حساباً', 'Need an account? Register')}
        </a>
        ${
          !isRegister
            ? `<button type="button" data-action="reset-password" style="background:none;border:none;color:var(--amber);cursor:pointer;">${tr(
                'نسيت كلمة المرور؟',
                'Forgot password?'
              )}</button>`
            : ''
        }
      </div>
    </div>
  </section>`;
}

function renderAccountPage() {
  if (!state.token) {
    return `<section class="container section"><div class="alert alert-warn">${tr('يرجى تسجيل الدخول لإدارة حسابك.', 'Sign in to manage your account.')} <a href="/login" data-nav="/login">${tr('دخول', 'Sign In')}</a></div></section>`;
  }
  const p = state.account.profile || {};
  return `
  <section class="container section">
    <span class="badge">ACCOUNT & CREDITS</span>
    <h1 style="margin:12px 0;">${tr('إدارة الحساب والرصيد', 'Account & Credit Ledger')}</h1>
    ${state.account.errorMsg ? `<div class="alert alert-err">${escapeHtml(state.account.errorMsg)}</div>` : ''}
    ${state.account.statusMsg ? `<div class="alert alert-ok">${escapeHtml(state.account.statusMsg)}</div>` : ''}

    <div class="grid-2">
      <div class="card">
        <h3>${tr('معلومات الحساب المشترك', 'Synced Profile')}</h3>
        <p><strong>${tr('البريد:', 'Email:')}</strong> ${escapeHtml(p.email || state.user?.email || '')}</p>
        <p><strong>${tr('الباقة:', 'Plan:')}</strong> <span class="status-pill">${escapeHtml(p.plan || 'FREE')}</span></p>
        <p><strong>${tr('الرصيد الحالي:', 'Credits:')}</strong> <span style="color:var(--cyan);font-weight:900;">${escapeHtml(String(p.credits ?? 0))} CR</span></p>
        <form id="profile-form" style="margin-top:14px;">
          <div class="field-group">
            <label class="field-label" for="prof-name">${tr('تعديل الاسم', 'Display Name')}</label>
            <input id="prof-name" class="input" value="${escapeHtml(p.displayName || '')}" required />
          </div>
          <div style="display:flex;flex-wrap:wrap;gap:10px;">
            <button type="submit" class="btn btn-primary">${tr('حفظ التعديلات', 'Save Profile')}</button>
            <button type="button" data-action="logout" class="btn btn-secondary">${tr('تسجيل الخروج', 'Sign Out')}</button>
            <button type="button" data-action="delete-account" class="btn btn-danger">${tr('حذف الحساب', 'Delete Account')}</button>
          </div>
        </form>
      </div>

      <div class="card">
        <h3>${tr('سجل العمليات الأخيرة', 'Recent Transactions')}</h3>
        ${
          state.account.transactions.length === 0
            ? `<p style="color:var(--text-muted);">${tr('لا توجد حركات رصيد مسجلة بعد.', 'No credit transactions recorded yet.')}</p>`
            : state.account.transactions
                .map(
                  (tx) => `<div style="padding:8px 0;border-bottom:1px solid var(--border);font-size:14px;">
                    <strong>${escapeHtml(tx.type || '')}</strong> — ${escapeHtml(String(tx.amount ?? 0))} CR
                    <div style="color:var(--text-muted);font-size:12px;">${escapeHtml(tx.description || '')}</div>
                  </div>`
                )
                .join('')
        }
      </div>
    </div>
  </section>`;
}

function renderWorkspacePage() {
  if (!state.token) {
    return `<section class="container section"><div class="alert alert-warn">${tr('يرجى تسجيل الدخول للوصول إلى مساحة المشاريع.', 'Please sign in to access Workspace.')} <a href="/login" data-nav="/login">${tr('دخول', 'Sign In')}</a></div></section>`;
  }
  return `
  <section class="container section">
    <span class="badge">AI WORKSPACE</span>
    <h1 style="margin:12px 0;">${tr('مساحة المشاريع المتزامنة', 'Synced AI Workspace')}</h1>
    ${state.workspace.errorMsg ? `<div class="alert alert-err">${escapeHtml(state.workspace.errorMsg)}</div>` : ''}

    <div class="grid-2">
      <div class="card">
        <h3>${tr('إنشاء مشروع جديد', 'Create New Project')}</h3>
        <form id="workspace-form">
          <div class="field-group">
            <label class="field-label" for="ws-name">${tr('اسم المشروع', 'Project Name')}</label>
            <input id="ws-name" class="input" required maxlength="200" />
          </div>
          <div class="field-group">
            <label class="field-label" for="ws-cat">${tr('التصنيف', 'Category')}</label>
            <select id="ws-cat" class="select">
              <option value="GENERAL">GENERAL</option>
              <option value="GAME">GAME</option>
              <option value="ROBLOX">ROBLOX</option>
              <option value="DESIGN">DESIGN</option>
              <option value="MUSIC">MUSIC</option>
              <option value="VIDEO">VIDEO</option>
            </select>
          </div>
          <div class="field-group">
            <label class="field-label" for="ws-desc">${tr('الوصف', 'Description')}</label>
            <textarea id="ws-desc" class="textarea" rows="2"></textarea>
          </div>
          <div class="field-group">
            <label class="field-label" for="ws-content">${tr('المحتوى / الكود / الخطوات', 'Content / Code')}</label>
            <textarea id="ws-content" class="textarea" rows="4"></textarea>
          </div>
          <button type="submit" class="btn btn-primary">${tr('حفظ ومزامنة مع التطبيق', 'Save & Sync')}</button>
        </form>
      </div>

      <div class="card">
        <h3>${tr('المشاريع المحفوظة', 'Saved Projects')}</h3>
        ${
          state.workspace.projects.length === 0
            ? `<p style="color:var(--text-muted);">${tr('لا توجد مشاريع بعد.', 'No projects yet.')}</p>`
            : state.workspace.projects
                .map(
                  (p, idx) => `
              <div style="padding:12px;border:1px solid var(--border);border-radius:12px;margin-bottom:10px;">
                <div style="display:flex;justify-content:space-between;align-items:center;">
                  <strong>${escapeHtml(p.name)}</strong>
                  <span class="status-pill">${escapeHtml(p.category || 'GENERAL')}</span>
                </div>
                <p style="font-size:13px;color:var(--text-muted);margin:6px 0;">${escapeHtml(p.description || '')}</p>
                <div style="display:flex;gap:8px;">
                  <button type="button" class="btn btn-secondary" data-action="export-proj" data-proj-idx="${idx}" style="min-height:36px;padding:6px 12px;">${tr('تصدير TXT', 'Export TXT')}</button>
                  <button type="button" class="btn btn-danger" data-action="delete-proj" data-proj-id="${escapeHtml(p.id)}" style="min-height:36px;padding:6px 12px;">${tr('حذف', 'Delete')}</button>
                </div>
              </div>`
                )
                .join('')
        }
      </div>
    </div>
  </section>`;
}

function renderOwnerPage() {
  if (!state.token || state.owner.errorMsg) {
    return `
    <section class="container section" style="max-width:600px;">
      <div class="card">
        <span class="badge" style="color:var(--red);border-color:var(--red);">SERVER VERIFIED PROTECTION</span>
        <h1 style="margin:12px 0;">${tr('لوحة تحكم المالك محمية', 'Owner Website Control Protected')}</h1>
        <p style="color:var(--text-muted);">
          ${escapeHtml(
            state.owner.errorMsg ||
              tr('الوصول مقتصر حصرياً على حساب المالك المُتحقق منه على الخادم.', 'Access is restricted strictly to the server-verified Owner account.')
          )}
        </p>
        <a href="/login" data-nav="/login" class="btn btn-primary">${tr('تسجيل الدخول بحساب المالك', 'Sign In as Owner')}</a>
      </div>
    </section>`;
  }

  const dash = state.owner.dashboard;
  const sm = dash?.siteMeta || state.siteMeta || {};
  const auto = dash?.autoSystem || {};

  return `
  <section class="container section">
    <span class="badge" style="color:var(--amber);border-color:var(--amber);">OWNER WEBSITE CONTROL</span>
    <h1 style="margin:12px 0;">${tr('لوحة تحكم المالك بالموقع والتطبيق', 'Owner Website & App Sync Control')}</h1>
    ${state.owner.statusMsg ? `<div class="alert alert-ok">${escapeHtml(state.owner.statusMsg)}</div>` : ''}

    <div class="grid-2">
      <div class="card">
        <h3>${tr('تحرير محتوى الموقع وإصدار APK', 'Website Metadata & APK Release')}</h3>
        <form id="owner-meta-form">
          <div class="field-group">
            <label class="field-label" for="own-hero-ar">Hero Title (AR)</label>
            <input id="own-hero-ar" class="input" value="${escapeHtml(sm.heroTitleAr || '')}" />
          </div>
          <div class="field-group">
            <label class="field-label" for="own-hero-en">Hero Title (EN)</label>
            <input id="own-hero-en" class="input" value="${escapeHtml(sm.heroTitleEn || '')}" />
          </div>
          <div class="field-group">
            <label class="field-label" for="own-ann-ar">${tr('إعلان عام (عربي)', 'Announcement (AR)')}</label>
            <input id="own-ann-ar" class="input" value="${escapeHtml(sm.announcementAr || '')}" />
          </div>
          <div class="field-group">
            <label class="field-label" for="own-ver">${tr('رقم الإصدار', 'Latest Version')}</label>
            <input id="own-ver" class="input" value="${escapeHtml(sm.latestVersion || '1.0.0')}" />
          </div>
          <div class="field-group">
            <label class="field-label" for="own-apk-url">${tr('رابط APK الرسمي (https:// فقط)', 'Official HTTPS APK URL')}</label>
            <input id="own-apk-url" class="input" value="${escapeHtml(sm.apkDownloadUrl || '')}" placeholder="https://..." />
          </div>
          <div class="field-group" style="display:flex;align-items:center;gap:8px;">
            <input id="own-apk-avail" type="checkbox" ${sm.apkAvailable ? 'checked' : ''} />
            <label for="own-apk-avail">${tr('تفعيل زر التحميل الرسمي في /download', 'Enable Official APK Download Button')}</label>
          </div>
          <div class="field-group">
            <label class="field-label" for="own-feat">${tr('ميزات التحديث', 'Update Features')}</label>
            <textarea id="own-feat" class="textarea" rows="2">${escapeHtml(sm.updateFeatures || '')}</textarea>
          </div>
          <button type="submit" class="btn btn-amber">${tr('حفظ ونشر على الموقع المشترك', 'Publish Live Updates')}</button>
        </form>
      </div>

      <div class="card">
        <h3>MALIK AUTO SYSTEM (Web Diagnostics)</h3>
        <p style="font-size:14px;color:var(--text-muted);">
          <strong>Status:</strong> ${escapeHtml(auto.status || 'HEALTHY')}<br/>
          <strong>Requests Tracked:</strong> ${escapeHtml(String(auto.totalRequests ?? 0))}<br/>
          <strong>Avg Latency:</strong> ${escapeHtml(String(auto.avgLatencyMs ?? 0))} ms<br/>
          <strong>Memory RSS:</strong> ${escapeHtml(String(auto.memoryRssMb ?? 0))} MB<br/>
          <strong>Auto-Repair Kill Switch:</strong> ${auto.autoRepairEnabled ? 'ENABLED' : 'PAUSED'}
        </p>
        <div style="display:flex;flex-wrap:wrap;gap:10px;margin-top:12px;">
          <button type="button" class="btn btn-primary" data-action="owner-diagnose">${tr('تشغيل فحص شامل', 'Run Diagnostics')}</button>
          <button type="button" class="btn ${auto.autoRepairEnabled ? 'btn-danger' : 'btn-secondary'}" data-action="owner-toggle-auto" data-next="${!auto.autoRepairEnabled}">
            ${auto.autoRepairEnabled ? tr('إيقاف الإصلاح التلقائي (Kill Switch)', 'Pause Auto-Repair') : tr('تفعيل الإصلاح التلقائي', 'Resume Auto-Repair')}
          </button>
        </div>
      </div>
    </div>
  </section>`;
}

function render404Page() {
  return `
  <section class="container section" style="text-align:center;max-width:600px;">
    <div class="card">
      <h1 style="font-size:46px;margin:0;color:var(--cyan);">404</h1>
      <h2>${escapeHtml(t(state.lang, 'notFoundTitle'))}</h2>
      <p style="color:var(--text-muted);">${escapeHtml(t(state.lang, 'notFoundDesc'))}</p>
      <a href="/" data-nav="/" class="btn btn-primary">${escapeHtml(t(state.lang, 'backHome'))}</a>
    </div>
  </section>`;
}

function renderCurrentRoute() {
  if (state.is404) return render404Page();
  switch (state.route) {
    case '/': return renderHomePage();
    case '/platform': return renderPlatformPage();
    case '/features': return renderFeaturesPage();
    case '/studios': return renderStudiosPage();
    case '/chat': return renderChatPage();
    case '/download': return renderDownloadPage();
    case '/updates': return renderUpdatesPage();
    case '/pricing': return renderPricingPage();
    case '/help': return renderHelpPage();
    case '/support': return renderSupportPage();
    case '/login': return renderAuthPage('login');
    case '/register': return renderAuthPage('register');
    case '/account': return renderAccountPage();
    case '/workspace': return renderWorkspacePage();
    case '/owner': return renderOwnerPage();
    default: return render404Page();
  }
}

function renderApp() {
  applyDocumentPrefs();
  const root = document.getElementById('app-root');
  if (!root) return;
  root.innerHTML = `
    <div class="bg-glow">
      ${renderNavbar()}
      ${renderAnnouncementBanner()}
      <main>${renderCurrentRoute()}</main>
      ${renderFooter()}
    </div>
  `;
}

/* ---------------- EVENT DELEGATION (CSP-SAFE) ---------------- */

document.addEventListener('click', async (e) => {
  const navEl = e.target.closest('[data-nav]');
  if (navEl) {
    e.preventDefault();
    navigate(navEl.getAttribute('data-nav'));
    return;
  }

  const actEl = e.target.closest('[data-action]');
  if (!actEl) return;
  const action = actEl.getAttribute('data-action');

  if (action === 'toggle-lang') {
    state.lang = state.lang === 'ar' ? 'en' : 'ar';
    localStorage.setItem(STORAGE_KEYS.lang, state.lang);
    updatePageTitle();
    renderApp();
  } else if (action === 'toggle-theme') {
    state.theme = state.theme === 'dark' ? 'light' : 'dark';
    localStorage.setItem(STORAGE_KEYS.theme, state.theme);
    renderApp();
  } else if (action === 'toggle-menu') {
    state.mobileMenuOpen = !state.mobileMenuOpen;
    renderApp();
  } else if (action === 'studio-tab') {
    state.studio.activeTab = actEl.getAttribute('data-studio');
    state.studio.errorMsg = '';
    state.studio.saveStatus = '';
    renderApp();
  } else if (action === 'save-studio-project') {
    const res = await apiFetch('/api/workspace', {
      method: 'POST',
      body: {
        name: `${state.studio.activeTab.toUpperCase()} — ${(state.studio.prompt || '').slice(0, 35)}`,
        category: state.studio.activeTab.toUpperCase(),
        description: state.studio.prompt,
        projectContent: state.studio.output,
      },
    });
    if (res.ok) {
      state.studio.saveStatus = tr('تم حفظ المشروع في Workspace بنجاح!', 'Saved to Workspace!');
      state.workspace.loadedOnce = false;
    } else {
      state.studio.errorMsg = localizedApiError(res.data, 'تعذر الحفظ.', 'Failed to save.');
    }
    renderApp();
  } else if (action === 'new-chat') {
    state.chat.activeId = '';
    state.chat.messages = [];
    state.chat.errorMsg = '';
    renderApp();
  } else if (action === 'select-conv') {
    await loadConversationMessages(actEl.getAttribute('data-conv-id'));
  } else if (action === 'rename-conv') {
    const cid = actEl.getAttribute('data-conv-id');
    const title = window.prompt(tr('أدخل الاسم الجديد للمحادثة:', 'Enter new chat title:'));
    if (title && title.trim()) {
      const res = await apiFetch(`/api/conversations/${encodeURIComponent(cid)}`, {
        method: 'PATCH',
        body: { title: title.trim() },
      });
      if (res.ok) {
        state.chat.conversations = state.chat.conversations.map((c) =>
          c.id === cid ? { ...c, title: title.trim() } : c
        );
        renderApp();
      }
    }
  } else if (action === 'delete-conv') {
    const cid = actEl.getAttribute('data-conv-id');
    if (window.confirm(tr('هل تريد حذف هذه المحادثة نهائياً؟', 'Delete this conversation?'))) {
      const res = await apiFetch(`/api/conversations/${encodeURIComponent(cid)}`, { method: 'DELETE' });
      if (res.ok) {
        state.chat.conversations = state.chat.conversations.filter((c) => c.id !== cid);
        if (state.chat.activeId === cid) {
          state.chat.activeId = '';
          state.chat.messages = [];
        }
        renderApp();
      }
    }
  } else if (action === 'copy-msg') {
    const msg = state.chat.messages[Number(actEl.getAttribute('data-msg-idx'))];
    if (msg) await navigator.clipboard?.writeText(msg.content || '').catch(() => {});
  } else if (action === 'edit-msg') {
    const msg = state.chat.messages[Number(actEl.getAttribute('data-msg-idx'))];
    if (msg) {
      state.chat.input = msg.content || '';
      renderApp();
    }
  } else if (action === 'regen-msg') {
    const idx = Number(actEl.getAttribute('data-msg-idx'));
    const prevUser = [...state.chat.messages.slice(0, idx)].reverse().find((m) => m.role === 'user');
    if (prevUser) {
      await sendChatPrompt(prevUser.content);
    }
  } else if (action === 'stop-chat') {
    if (state.chat.abortCtrl) {
      state.chat.abortCtrl.abort();
      state.chat.loading = false;
      renderApp();
    }
  } else if (action === 'clear-attachment') {
    state.chat.attachmentName = '';
    state.chat.attachmentText = '';
    state.chat.imageBase64 = '';
    state.chat.imageMimeType = '';
    renderApp();
  } else if (action === 'reset-password') {
    const emailEl = document.getElementById('auth-email');
    const email = (emailEl?.value || '').trim();
    if (!email) {
      state.authBanner = { type: 'err', text: tr('أدخل البريد الإلكتروني أولاً.', 'Enter your email first.') };
      renderApp();
      return;
    }
    const res = await apiFetch('/api/auth/reset-password', { method: 'POST', body: { email } });
    state.authBanner = {
      type: res.ok ? 'ok' : 'err',
      text: localizedApiError(res.data, 'تم إرسال رابط الاستعادة.', 'Reset link sent.'),
    };
    renderApp();
  } else if (action === 'logout') {
    clearSession();
    navigate('/');
  } else if (action === 'delete-account') {
    if (window.confirm(tr('تأكيد حذف حسابك نهائياً؟', 'Permanently delete your account?'))) {
      const res = await apiFetch('/api/account/me', { method: 'DELETE' });
      if (res.ok) {
        clearSession();
        navigate('/');
      } else {
        state.account.errorMsg = localizedApiError(res.data, 'تعذر حذف الحساب.', 'Failed to delete account.');
        renderApp();
      }
    }
  } else if (action === 'export-proj') {
    const proj = state.workspace.projects[Number(actEl.getAttribute('data-proj-idx'))];
    if (proj) {
      const blob = new Blob([`# ${proj.name}\n\n${proj.description || ''}\n\n${proj.projectContent || ''}`], {
        type: 'text/plain;charset=utf-8',
      });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `${(proj.name || 'project').replace(/[^a-z0-9_-]+/gi, '_')}.txt`;
      a.click();
      URL.revokeObjectURL(url);
    }
  } else if (action === 'delete-proj') {
    const pid = actEl.getAttribute('data-proj-id');
    const res = await apiFetch(`/api/workspace/${encodeURIComponent(pid)}`, { method: 'DELETE' });
    if (res.ok) {
      state.workspace.projects = state.workspace.projects.filter((p) => p.id !== pid);
      renderApp();
    }
  } else if (action === 'owner-diagnose') {
    const res = await apiFetch('/api/owner/auto-system/diagnose', { method: 'POST', body: {} });
    if (res.ok && state.owner.dashboard) {
      state.owner.dashboard.autoSystem = res.data.autoSystem;
      state.owner.statusMsg = tr('تم تحديث تقرير MALIK AUTO SYSTEM.', 'Diagnostics refreshed.');
      renderApp();
    }
  } else if (action === 'owner-toggle-auto') {
    const next = actEl.getAttribute('data-next') === 'true';
    const res = await apiFetch('/api/owner/auto-system/toggle', { method: 'POST', body: { enabled: next } });
    if (res.ok && state.owner.dashboard) {
      state.owner.dashboard.autoSystem = res.data.autoSystem;
      renderApp();
    }
  }
});

document.addEventListener('input', (e) => {
  if (e.target.id === 'chat-search') {
    state.chat.search = e.target.value;
    renderApp();
    const el = document.getElementById('chat-search');
    if (el) {
      el.focus();
      el.setSelectionRange(el.value.length, el.value.length);
    }
  } else if (e.target.id === 'chat-input') {
    state.chat.input = e.target.value;
  } else if (e.target.id === 'studio-prompt') {
    state.studio.prompt = e.target.value;
  }
});

document.addEventListener('change', (e) => {
  if (e.target.id === 'chat-file-input' && e.target.files?.[0]) {
    const file = e.target.files[0];
    state.chat.attachmentName = file.name;
    if (file.type.startsWith('image/')) {
      const reader = new FileReader();
      reader.onload = () => {
        const result = String(reader.result || '');
        const comma = result.indexOf(',');
        state.chat.imageBase64 = comma >= 0 ? result.slice(comma + 1) : '';
        state.chat.imageMimeType = file.type;
        state.chat.attachmentText = '';
        renderApp();
      };
      reader.readAsDataURL(file);
    } else {
      const reader = new FileReader();
      reader.onload = () => {
        state.chat.attachmentText = String(reader.result || '').slice(0, 12000);
        state.chat.imageBase64 = '';
        renderApp();
      };
      reader.readAsText(file);
    }
  }
});

async function sendChatPrompt(promptText) {
  state.chat.loading = true;
  state.chat.errorMsg = '';
  state.chat.abortCtrl = new AbortController();
  const optimisticUser = { role: 'user', content: promptText || `[${state.chat.attachmentName}]` };
  state.chat.messages = [...state.chat.messages, optimisticUser];
  state.chat.input = '';
  renderApp();

  try {
    const res = await apiFetch('/api/chat', {
      method: 'POST',
      signal: state.chat.abortCtrl.signal,
      body: {
        conversationId: state.chat.activeId,
        prompt: promptText,
        history: state.chat.messages.slice(-10),
        attachmentName: state.chat.attachmentName,
        attachmentText: state.chat.attachmentText,
        imageBase64: state.chat.imageBase64,
        imageMimeType: state.chat.imageMimeType,
      },
    });
    state.chat.loading = false;
    state.chat.attachmentName = '';
    state.chat.attachmentText = '';
    state.chat.imageBase64 = '';

    if (res.ok) {
      state.chat.activeId = res.data.conversationId || state.chat.activeId;
      state.chat.messages = [...state.chat.messages, { role: 'model', content: res.data.reply }];
      state.chat.loadedOnce = false;
    } else {
      state.chat.errorMsg = localizedApiError(res.data, 'تعذر إرسال الرسالة.', 'Failed to send message.');
    }
  } catch (err) {
    state.chat.loading = false;
    if (err?.name !== 'AbortError') {
      state.chat.errorMsg = tr('حدث خطأ في الاتصال بالخادم.', 'Connection error.');
    }
  }
  renderApp();
}

document.addEventListener('submit', async (e) => {
  e.preventDefault();

  if (e.target.id === 'chat-form') {
    const text = (document.getElementById('chat-input')?.value || '').trim();
    if (!text && !state.chat.imageBase64 && !state.chat.attachmentText) return;
    await sendChatPrompt(text);
  } else if (e.target.id === 'studio-form') {
    const prompt = (document.getElementById('studio-prompt')?.value || '').trim();
    if (!prompt) return;
    state.studio.loading = true;
    state.studio.errorMsg = '';
    state.studio.saveStatus = '';
    renderApp();
    const res = await apiFetch('/api/studios/generate', {
      method: 'POST',
      body: { studioMode: state.studio.activeTab, prompt },
    });
    state.studio.loading = false;
    if (res.ok) state.studio.output = res.data.output;
    else state.studio.errorMsg = localizedApiError(res.data, 'فشل التوليد.', 'Generation failed.');
    renderApp();
  } else if (e.target.id === 'auth-form') {
    const mode = e.target.getAttribute('data-auth-mode');
    const email = (document.getElementById('auth-email')?.value || '').trim();
    const password = document.getElementById('auth-pass')?.value || '';
    const displayName = (document.getElementById('auth-name')?.value || '').trim();
    const endpoint = mode === 'register' ? '/api/auth/register' : '/api/auth/login';
    const res = await apiFetch(endpoint, {
      method: 'POST',
      body: { email, password, displayName, preferredLanguage: state.lang },
    });
    if (res.ok && res.data?.idToken) {
      saveSession(res.data.idToken, res.data.user);
      state.authBanner = { type: '', text: '' };
      navigate(res.data.user?.isOwner ? '/owner' : '/account');
    } else {
      state.authBanner = { type: 'err', text: localizedApiError(res.data, 'فشل تسجيل الدخول.', 'Authentication failed.') };
      renderApp();
    }
  } else if (e.target.id === 'profile-form') {
    const displayName = (document.getElementById('prof-name')?.value || '').trim();
    const res = await apiFetch('/api/account/me', {
      method: 'PATCH',
      body: { displayName, preferredLanguage: state.lang },
    });
    if (res.ok) {
      state.account.profile = res.data.profile;
      state.account.statusMsg = tr('تم تحديث الملف الشخصي.', 'Profile updated.');
    } else {
      state.account.errorMsg = localizedApiError(res.data, 'تعذر التحديث.', 'Update failed.');
    }
    renderApp();
  } else if (e.target.id === 'workspace-form') {
    const name = (document.getElementById('ws-name')?.value || '').trim();
    const category = document.getElementById('ws-cat')?.value || 'GENERAL';
    const description = (document.getElementById('ws-desc')?.value || '').trim();
    const projectContent = (document.getElementById('ws-content')?.value || '').trim();
    const res = await apiFetch('/api/workspace', {
      method: 'POST',
      body: { name, category, description, projectContent },
    });
    if (res.ok) {
      state.workspace.projects = [res.data.project, ...state.workspace.projects];
      renderApp();
    } else {
      state.workspace.errorMsg = localizedApiError(res.data, 'تعذر إنشاء المشروع.', 'Failed to create project.');
      renderApp();
    }
  } else if (e.target.id === 'support-form') {
    const subject = (document.getElementById('sup-subject')?.value || '').trim();
    const category = document.getElementById('sup-cat')?.value || 'other';
    const message = (document.getElementById('sup-msg')?.value || '').trim();
    const res = await apiFetch('/api/support', { method: 'POST', body: { subject, category, message } });
    if (res.ok) {
      state.support.tickets = [res.data.ticket, ...state.support.tickets];
      state.support.statusMsg = tr('تم إرسال التذكرة وحفظها في السجل.', 'Support ticket submitted.');
    } else {
      state.support.errorMsg = localizedApiError(res.data, 'تعذر الإرسال.', 'Failed to submit ticket.');
    }
    renderApp();
  } else if (e.target.id === 'owner-meta-form') {
    const res = await apiFetch('/api/owner/site-meta', {
      method: 'POST',
      body: {
        heroTitleAr: document.getElementById('own-hero-ar')?.value || '',
        heroTitleEn: document.getElementById('own-hero-en')?.value || '',
        announcementAr: document.getElementById('own-ann-ar')?.value || '',
        latestVersion: document.getElementById('own-ver')?.value || '1.0.0',
        apkDownloadUrl: document.getElementById('own-apk-url')?.value || '',
        apkAvailable: Boolean(document.getElementById('own-apk-avail')?.checked),
        updateFeatures: document.getElementById('own-feat')?.value || '',
      },
    });
    if (res.ok) {
      state.siteMeta = res.data.siteMeta;
      if (state.owner.dashboard) state.owner.dashboard.siteMeta = res.data.siteMeta;
      state.owner.statusMsg = tr('تم نشر تحديثات الموقع وحفظها في Firestore.', 'Website metadata published to shared Firestore.');
    } else {
      state.owner.errorMsg = localizedApiError(res.data, 'فشل الحفظ.', 'Save failed.');
    }
    renderApp();
  }
});

window.addEventListener('popstate', () => {
  state.route = window.location.pathname || '/';
  state.is404 = !KNOWN_ROUTES.includes(state.route);
  updatePageTitle();
  hydrateRouteData();
  renderApp();
});

updatePageTitle();
renderApp();
refreshGlobalState();
hydrateRouteData();
