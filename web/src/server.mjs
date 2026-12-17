import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  APP_CONFIG,
  PUBLIC_DIR,
  RELEASES_DIR,
  getApkStatus,
} from './config.mjs';
import {
  applySecurityHeaders,
  extractBearerToken,
  isVerifiedOwner,
  readJsonBody,
  sanitizeText,
  sendJson,
  SlidingWindowRateLimiter,
} from './security.mjs';
import { autoSystemWeb } from './autoSystemWeb.mjs';
import {
  firebaseAuthRequest,
  firestoreCreate,
  firestoreDelete,
  firestoreGet,
  firestoreList,
  firestoreSet,
  isFirebaseAuthConfigured,
  loadPublicSiteMeta,
  verifyFirebaseIdToken,
} from './firebaseBridge.mjs';
import { generateMalikAiResponse, isAiBackendConfigured } from './geminiBackend.mjs';
import {
  buildRobotsTxt,
  buildSitemapXml,
  renderHtmlPage,
  VALID_ROUTES,
} from './seoPages.mjs';

const STATIC_MIME = {
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.json': 'application/json; charset=utf-8',
  '.ico': 'image/x-icon',
};

export function createMalikWebServer(deps = {}) {
  const apiLimiter = new SlidingWindowRateLimiter(60_000, 90);
  const aiAndAuthLimiter = new SlidingWindowRateLimiter(60_000, 25);

  const authVerifier = deps.verifyFirebaseIdToken || verifyFirebaseIdToken;
  const aiGenerator = deps.generateMalikAiResponse || generateMalikAiResponse;
  const siteMetaLoader = deps.loadPublicSiteMeta || loadPublicSiteMeta;

  async function requireAuth(req, res) {
    const token = extractBearerToken(req);
    if (!token) {
      sendJson(res, 401, {
        ok: false,
        code: 'AUTH_REQUIRED',
        messageAr: 'يرجى تسجيل الدخول للمتابعة.',
        messageEn: 'Authentication required.',
      });
      return null;
    }
    try {
      const user = await authVerifier(token);
      if (!user) {
        sendJson(res, 401, {
          ok: false,
          code: 'INVALID_SESSION',
          messageAr: 'انتهت صلاحية الجلسة، يرجى إعادة تسجيل الدخول.',
          messageEn: 'Invalid or expired session.',
        });
        return null;
      }
      return { user, token };
    } catch (err) {
      sendJson(res, err.statusCode || 401, {
        ok: false,
        code: err.code || 'AUTH_ERROR',
        messageAr: 'تعذر التحقق من الجلسة.',
        messageEn: 'Session verification failed.',
      });
      return null;
    }
  }

  async function requireOwner(req, res) {
    const auth = await requireAuth(req, res);
    if (!auth) return null;
    if (!isVerifiedOwner(auth.user)) {
      autoSystemWeb.recordError(
        'SECURITY',
        'HIGH',
        'Unauthorized Owner access blocked',
        `uid=${auth.user.uid}`
      );
      sendJson(res, 403, {
        ok: false,
        code: 'OWNER_FORBIDDEN',
        messageAr: 'الوصول مقتصر على حساب المالك فقط.',
        messageEn: 'Access restricted to verified platform Owner only.',
      });
      return null;
    }
    return auth;
  }

  const server = http.createServer(async (req, res) => {
    const started = Date.now();
    const urlObj = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
    const pathname = urlObj.pathname;
    const method = req.method || 'GET';
    const clientIp = String(req.headers['x-forwarded-for'] || req.socket.remoteAddress || 'local')
      .split(',')[0]
      .trim();

    try {
      // Rate limiting on /api routes
      if (pathname.startsWith('/api/')) {
        const isSensitive =
          pathname.startsWith('/api/auth/') ||
          pathname.startsWith('/api/chat') ||
          pathname.startsWith('/api/studios/') ||
          pathname.startsWith('/api/owner/');
        const check = (isSensitive ? aiAndAuthLimiter : apiLimiter).check(clientIp);
        if (!check.allowed) {
          sendJson(res, 429, {
            ok: false,
            code: 'RATE_LIMITED',
            messageAr: 'تم تجاوز حد الطلبات المسموح به، يرجى الانتظار قليلاً.',
            messageEn: 'Too many requests. Please slow down.',
          });
          return;
        }
      }

      // 1. SEO Routes
      if (pathname === '/sitemap.xml' && method === 'GET') {
        applySecurityHeaders(res, false);
        res.writeHead(200, { 'Content-Type': 'application/xml; charset=utf-8' });
        res.end(buildSitemapXml());
        return;
      }
      if (pathname === '/robots.txt' && method === 'GET') {
        applySecurityHeaders(res, false);
        res.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' });
        res.end(buildRobotsTxt());
        return;
      }

      // 2. Real APK Download Endpoint (never serves fake files!)
      if (pathname === '/download/malik-ai-release.apk' && method === 'GET') {
        const apkPath = path.join(RELEASES_DIR, 'malik-ai-release.apk');
        if (!fs.existsSync(apkPath)) {
          sendJson(res, 404, {
            ok: false,
            code: 'APK_NOT_PUBLISHED',
            status: 'COMING_SOON',
            messageAr: 'ملف APK الرسمي غير متاح للتحميل المباشر بعد (COMING SOON).',
            messageEn: 'Official signed APK is not published yet (COMING SOON).',
          });
          return;
        }
        applySecurityHeaders(res, false);
        const stat = fs.statSync(apkPath);
        res.writeHead(200, {
          'Content-Type': 'application/vnd.android.package-archive',
          'Content-Length': stat.size,
          'Content-Disposition': 'attachment; filename="MALIK-AI-official.apk"',
        });
        fs.createReadStream(apkPath).pipe(res);
        return;
      }

      // 3. Health & Public Metadata APIs
      if (pathname === '/api/health' && method === 'GET') {
        const apk = getApkStatus();
        sendJson(res, 200, {
          ok: true,
          platform: APP_CONFIG.platformTitle,
          version: APP_CONFIG.version,
          services: {
            firebaseAuthConfigured: isFirebaseAuthConfigured(),
            aiBackendConfigured: isAiBackendConfigured(),
            sharedProjectId: APP_CONFIG.firebaseProjectId,
            sharedDatabaseId: APP_CONFIG.firestoreDatabaseId,
            apkAvailable: apk.apkAvailable,
          },
          autoSystem: autoSystemWeb.runSafeDiagnostics(),
        });
        return;
      }

      if (pathname === '/api/public/meta' && method === 'GET') {
        const siteMeta = await siteMetaLoader();
        sendJson(res, 200, {
          ok: true,
          siteMeta,
          capabilities: {
            authConfigured: isFirebaseAuthConfigured(),
            aiConfigured: isAiBackendConfigured(),
          },
        });
        return;
      }

      // 4. Authentication Endpoints (Shared Firebase Auth + Firestore Profile)
      if (pathname === '/api/auth/register' && method === 'POST') {
        const body = await readJsonBody(req);
        const email = sanitizeText(body.email, 256).toLowerCase();
        const password = String(body.password || '');
        const displayName = sanitizeText(body.displayName, 128) || 'MALIK AI User';

        if (!email.includes('@') || password.length < 6) {
          sendJson(res, 400, {
            ok: false,
            code: 'INVALID_INPUT',
            messageAr: 'يرجى إدخال بريد إلكتروني صحيح وكلمة مرور لا تقل عن 6 أحرف.',
            messageEn: 'Valid email and password (min 6 chars) are required.',
          });
          return;
        }

        const authData = await firebaseAuthRequest('accounts:signUp', {
          email,
          password,
          returnSecureToken: true,
        });
        if (displayName) {
          await firebaseAuthRequest('accounts:update', {
            idToken: authData.idToken,
            displayName,
            returnSecureToken: false,
          }).catch(() => {});
        }
        const isOwnerAccount = email === APP_CONFIG.ownerEmail;
        const now = new Date();
        const profilePayload = {
          userId: authData.localId,
          email,
          displayName,
          credits: isOwnerAccount ? 1000000 : 25,
          plan: isOwnerAccount ? 'ULTRA' : 'FREE',
          role: isOwnerAccount ? 'owner' : 'user',
          preferredLanguage: sanitizeText(body.preferredLanguage, 4) === 'en' ? 'en' : 'ar',
          createdAt: now,
          updatedAt: now,
        };
        await firestoreSet(`users/${authData.localId}`, profilePayload, authData.idToken);

        sendJson(res, 201, {
          ok: true,
          idToken: authData.idToken,
          refreshToken: authData.refreshToken,
          user: {
            uid: authData.localId,
            email,
            displayName,
            isOwner: isOwnerAccount,
          },
          profile: profilePayload,
        });
        return;
      }

      if (pathname === '/api/auth/login' && method === 'POST') {
        const body = await readJsonBody(req);
        const email = sanitizeText(body.email, 256).toLowerCase();
        const password = String(body.password || '');
        if (!email || !password) {
          sendJson(res, 400, {
            ok: false,
            code: 'INVALID_INPUT',
            messageAr: 'يرجى إدخال البريد الإلكتروني وكلمة المرور.',
            messageEn: 'Email and password are required.',
          });
          return;
        }

        const authData = await firebaseAuthRequest('accounts:signInWithPassword', {
          email,
          password,
          returnSecureToken: true,
        });
        let profile = await firestoreGet(`users/${authData.localId}`, authData.idToken);
        const isOwnerAccount = email === APP_CONFIG.ownerEmail;
        if (!profile) {
          const now = new Date();
          profile = {
            userId: authData.localId,
            email,
            displayName: authData.displayName || 'MALIK AI User',
            credits: isOwnerAccount ? 1000000 : 25,
            plan: isOwnerAccount ? 'ULTRA' : 'FREE',
            role: isOwnerAccount ? 'owner' : 'user',
            preferredLanguage: 'ar',
            createdAt: now,
            updatedAt: now,
          };
          await firestoreSet(`users/${authData.localId}`, profile, authData.idToken);
        }

        sendJson(res, 200, {
          ok: true,
          idToken: authData.idToken,
          refreshToken: authData.refreshToken,
          user: {
            uid: authData.localId,
            email,
            displayName: profile.displayName || authData.displayName || '',
            isOwner: isOwnerAccount,
          },
          profile,
        });
        return;
      }

      if (pathname === '/api/auth/reset-password' && method === 'POST') {
        const body = await readJsonBody(req);
        const email = sanitizeText(body.email, 256).toLowerCase();
        if (!email.includes('@')) {
          sendJson(res, 400, {
            ok: false,
            code: 'INVALID_EMAIL',
            messageAr: 'أدخل بريدًا إلكترونيًا صحيحًا.',
            messageEn: 'Please provide a valid email.',
          });
          return;
        }
        await firebaseAuthRequest('accounts:sendOobCode', {
          requestType: 'PASSWORD_RESET',
          email,
        });
        sendJson(res, 200, {
          ok: true,
          messageAr: 'تم إرسال رابط استعادة كلمة المرور إلى بريدك الإلكتروني.',
          messageEn: 'Password reset link sent to your email.',
        });
        return;
      }

      // 5. Authenticated Account & Sync Routes
      if (pathname === '/api/account/me' && method === 'GET') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const profile = await firestoreGet(`users/${auth.user.uid}`, auth.token);
        const transactions = await firestoreList(
          `users/${auth.user.uid}/transactions`,
          auth.token,
          30
        ).catch(() => []);
        const config = await firestoreGet('config/platform', auth.token).catch(() => null);
        sendJson(res, 200, {
          ok: true,
          user: { ...auth.user, isOwner: isVerifiedOwner(auth.user) },
          profile,
          transactions,
          platformConfig: config,
        });
        return;
      }

      if (pathname === '/api/account/me' && method === 'PATCH') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const body = await readJsonBody(req);
        const existing = await firestoreGet(`users/${auth.user.uid}`, auth.token);
        if (!existing) {
          sendJson(res, 404, { ok: false, messageAr: 'الحساب غير موجود.' });
          return;
        }
        const updatedProfile = {
          userId: existing.userId,
          email: existing.email,
          displayName: sanitizeText(body.displayName, 128) || existing.displayName,
          credits: existing.credits, // immutable by client self-update
          plan: existing.plan,
          role: existing.role || 'user', // strictly preserved; cannot escalate
          preferredLanguage:
            body.preferredLanguage === 'en' ? 'en' : body.preferredLanguage === 'ar' ? 'ar' : existing.preferredLanguage || 'ar',
          createdAt: existing.createdAt ? new Date(existing.createdAt) : new Date(),
          updatedAt: new Date(),
        };
        await firestoreSet(`users/${auth.user.uid}`, updatedProfile, auth.token);
        sendJson(res, 200, { ok: true, profile: updatedProfile });
        return;
      }

      if (pathname === '/api/account/me' && method === 'DELETE') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        await firebaseAuthRequest('accounts:delete', { idToken: auth.token });
        sendJson(res, 200, {
          ok: true,
          messageAr: 'تم حذف حساب المصادقة بنجاح.',
          messageEn: 'Account deleted successfully.',
        });
        return;
      }

      // 6. Synced Conversations & Chat Routes
      if (pathname === '/api/conversations' && method === 'GET') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const items = await firestoreList(`users/${auth.user.uid}/conversations`, auth.token, 40);
        sendJson(res, 200, { ok: true, conversations: items });
        return;
      }

      if (pathname === '/api/conversations' && method === 'POST') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const body = await readJsonBody(req);
        const title = sanitizeText(body.title, 200) || 'محادثة جديدة';
        const now = new Date();
        const conv = await firestoreCreate(
          `users/${auth.user.uid}/conversations`,
          '',
          { userId: auth.user.uid, title, folder: 'General', createdAt: now, updatedAt: now },
          auth.token
        );
        sendJson(res, 201, { ok: true, conversation: conv });
        return;
      }

      const convMsgMatch = pathname.match(/^\/api\/conversations\/([a-zA-Z0-9_-]+)\/messages$/);
      if (convMsgMatch && method === 'GET') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const convId = convMsgMatch[1];
        const messages = await firestoreList(
          `users/${auth.user.uid}/conversations/${convId}/messages`,
          auth.token,
          100
        );
        sendJson(res, 200, { ok: true, messages });
        return;
      }

      const convIdMatch = pathname.match(/^\/api\/conversations\/([a-zA-Z0-9_-]+)$/);
      if (convIdMatch && method === 'PATCH') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const convId = convIdMatch[1];
        const body = await readJsonBody(req);
        const existing = await firestoreGet(
          `users/${auth.user.uid}/conversations/${convId}`,
          auth.token
        );
        if (!existing) {
          sendJson(res, 404, { ok: false, messageAr: 'المحادثة غير موجودة.' });
          return;
        }
        const updated = await firestoreSet(
          `users/${auth.user.uid}/conversations/${convId}`,
          {
            userId: existing.userId,
            title: sanitizeText(body.title, 200) || existing.title,
            folder: existing.folder || 'General',
            createdAt: new Date(existing.createdAt),
            updatedAt: new Date(),
          },
          auth.token
        );
        sendJson(res, 200, { ok: true, conversation: updated });
        return;
      }

      if (convIdMatch && method === 'DELETE') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        await firestoreDelete(
          `users/${auth.user.uid}/conversations/${convIdMatch[1]}`,
          auth.token
        );
        sendJson(res, 200, { ok: true });
        return;
      }

      // 7. Live AI Chat & Studio Generation Proxy
      if (pathname === '/api/chat' && method === 'POST') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const body = await readJsonBody(req, 5_000_000);
        const prompt = sanitizeText(body.prompt, 12000);
        const attachmentText = sanitizeText(body.attachmentText || '', 12000);
        const imageBase64 = typeof body.imageBase64 === 'string' ? body.imageBase64 : '';
        const imageMimeType = sanitizeText(body.imageMimeType || 'image/png', 64);

        if (!prompt && !imageBase64 && !attachmentText) {
          sendJson(res, 400, { ok: false, messageAr: 'الرسالة فارغة.' });
          return;
        }

        const aiResult = await aiGenerator({
          prompt,
          history: Array.isArray(body.history) ? body.history : [],
          attachmentText,
          imageBase64,
          imageMimeType,
          studioMode: 'chat',
        });

        let conversationId = sanitizeText(body.conversationId || '', 128);
        const now = new Date();
        if (!conversationId) {
          const conv = await firestoreCreate(
            `users/${auth.user.uid}/conversations`,
            '',
            {
              userId: auth.user.uid,
              title: (prompt || 'محادثة جديدة').slice(0, 40),
              folder: 'General',
              createdAt: now,
              updatedAt: now,
            },
            auth.token
          );
          conversationId = conv.id;
        }

        await firestoreCreate(
          `users/${auth.user.uid}/conversations/${conversationId}/messages`,
          '',
          {
            userId: auth.user.uid,
            role: 'user',
            content: prompt || '[مرفق]',
            attachmentType: imageBase64 ? 'image' : attachmentText ? 'document' : 'none',
            attachmentUrl: sanitizeText(body.attachmentName || '', 200),
            timestamp: now,
          },
          auth.token
        );

        await firestoreCreate(
          `users/${auth.user.uid}/conversations/${conversationId}/messages`,
          '',
          {
            userId: auth.user.uid,
            role: 'model',
            content: aiResult.text,
            attachmentType: 'none',
            attachmentUrl: '',
            timestamp: new Date(),
          },
          auth.token
        );

        sendJson(res, 200, {
          ok: true,
          conversationId,
          reply: aiResult.text,
        });
        return;
      }

      if (pathname === '/api/studios/generate' && method === 'POST') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const body = await readJsonBody(req, 5_000_000);
        const studioMode = sanitizeText(body.studioMode, 32);
        const prompt = sanitizeText(body.prompt, 12000);
        if (!['image', 'video', 'music', 'game', 'roblox', 'design', 'workspace'].includes(studioMode)) {
          sendJson(res, 400, { ok: false, messageAr: 'نوع الاستوديو غير صالح.' });
          return;
        }
        if (!prompt) {
          sendJson(res, 400, { ok: false, messageAr: 'يرجى كتابة وصف للعمل المطلوب.' });
          return;
        }

        const aiResult = await aiGenerator({
          prompt,
          imageBase64: typeof body.imageBase64 === 'string' ? body.imageBase64 : '',
          imageMimeType: sanitizeText(body.imageMimeType || 'image/png', 64),
          studioMode,
        });

        sendJson(res, 200, {
          ok: true,
          studioMode,
          output: aiResult.text,
        });
        return;
      }

      // 8. Synced Workspace Projects
      if (pathname === '/api/workspace' && method === 'GET') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const projects = await firestoreList(`users/${auth.user.uid}/projects`, auth.token, 50);
        sendJson(res, 200, { ok: true, projects });
        return;
      }

      if (pathname === '/api/workspace' && method === 'POST') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const body = await readJsonBody(req);
        const name = sanitizeText(body.name, 200);
        const description = sanitizeText(body.description, 5000);
        const category = ['GENERAL', 'GAME', 'ROBLOX', 'DESIGN', 'MUSIC', 'VIDEO'].includes(body.category)
          ? body.category
          : 'GENERAL';
        if (!name) {
          sendJson(res, 400, { ok: false, messageAr: 'اسم المشروع مطلوب.' });
          return;
        }
        const now = new Date();
        const saved = await firestoreCreate(
          `users/${auth.user.uid}/projects`,
          '',
          {
            userId: auth.user.uid,
            name,
            description,
            category,
            filesCount: Number(body.filesCount || 1),
            projectContent: sanitizeText(body.projectContent || '', 50000),
            createdAt: now,
            updatedAt: now,
          },
          auth.token
        );
        sendJson(res, 201, { ok: true, project: saved });
        return;
      }

      const projIdMatch = pathname.match(/^\/api\/workspace\/([a-zA-Z0-9_-]+)$/);
      if (projIdMatch && method === 'DELETE') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        await firestoreDelete(`users/${auth.user.uid}/projects/${projIdMatch[1]}`, auth.token);
        sendJson(res, 200, { ok: true });
        return;
      }

      // 9. Support Tickets (Synced to shared Firestore)
      if (pathname === '/api/support' && method === 'GET') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const tickets = await firestoreList(
          `users/${auth.user.uid}/support_tickets`,
          auth.token,
          30
        );
        sendJson(res, 200, { ok: true, tickets });
        return;
      }

      if (pathname === '/api/support' && method === 'POST') {
        const auth = await requireAuth(req, res);
        if (!auth) return;
        const body = await readJsonBody(req);
        const subject = sanitizeText(body.subject, 200);
        const message = sanitizeText(body.message, 5000);
        const category = ['login', 'download', 'billing', 'chat', 'studio', 'bug', 'other'].includes(body.category)
          ? body.category
          : 'other';
        if (!subject || !message) {
          sendJson(res, 400, {
            ok: false,
            messageAr: 'يرجى إدخال عنوان الطلب وتفاصيله.',
          });
          return;
        }
        const now = new Date();
        const ticket = await firestoreCreate(
          `users/${auth.user.uid}/support_tickets`,
          '',
          {
            userId: auth.user.uid,
            email: auth.user.email,
            subject,
            category,
            message,
            status: 'OPEN',
            ownerReply: '',
            createdAt: now,
            updatedAt: now,
          },
          auth.token
        );
        sendJson(res, 201, { ok: true, ticket });
        return;
      }

      // 10. Server-Verified OWNER Website Control Routes
      if (pathname === '/api/owner/dashboard' && method === 'GET') {
        const auth = await requireOwner(req, res);
        if (!auth) return;
        const siteMeta = await siteMetaLoader();
        const config = await firestoreGet('config/platform', auth.token).catch(() => null);
        sendJson(res, 200, {
          ok: true,
          ownerEmail: auth.user.email,
          siteMeta,
          platformConfig: config,
          autoSystem: autoSystemWeb.runSafeDiagnostics(),
        });
        return;
      }

      if (pathname === '/api/owner/site-meta' && method === 'POST') {
        const auth = await requireOwner(req, res);
        if (!auth) return;
        const body = await readJsonBody(req);
        const current = await siteMetaLoader();
        autoSystemWeb.createSnapshot('pre_site_meta_update', current);

        const nextMeta = {
          heroTitleAr: sanitizeText(body.heroTitleAr, 300) || current.heroTitleAr,
          heroTitleEn: sanitizeText(body.heroTitleEn, 300) || current.heroTitleEn,
          heroSubtitleAr: sanitizeText(body.heroSubtitleAr, 1000) || current.heroSubtitleAr,
          heroSubtitleEn: sanitizeText(body.heroSubtitleEn, 1000) || current.heroSubtitleEn,
          announcementAr: sanitizeText(body.announcementAr ?? current.announcementAr, 1000),
          announcementEn: sanitizeText(body.announcementEn ?? current.announcementEn, 1000),
          latestVersion: sanitizeText(body.latestVersion, 50) || current.latestVersion,
          apkAvailable: Boolean(body.apkAvailable),
          apkDownloadUrl: sanitizeText(body.apkDownloadUrl ?? '', 2048),
          apkSize: sanitizeText(body.apkSize ?? current.apkSize, 64),
          apkReleaseDate: sanitizeText(body.apkReleaseDate ?? current.apkReleaseDate, 64),
          updateFeatures: sanitizeText(body.updateFeatures ?? current.updateFeatures, 3000),
          updateFixes: sanitizeText(body.updateFixes ?? current.updateFixes, 3000),
          updatePerfImprovements: sanitizeText(
            body.updatePerfImprovements ?? current.updatePerfImprovements,
            3000
          ),
          updatedAt: new Date(),
        };

        if (nextMeta.apkAvailable && !/^https:\/\/.+/.test(nextMeta.apkDownloadUrl)) {
          sendJson(res, 400, {
            ok: false,
            messageAr: 'يجب أن يبدأ رابط التحميل الرسمي بـ https:// عندما يكون التوفر مفعلاً.',
          });
          return;
        }

        const saved = await firestoreSet('public_content/site_meta', nextMeta, auth.token);
        sendJson(res, 200, { ok: true, siteMeta: saved });
        return;
      }

      if (pathname === '/api/owner/auto-system/toggle' && method === 'POST') {
        const auth = await requireOwner(req, res);
        if (!auth) return;
        const body = await readJsonBody(req);
        autoSystemWeb.setAutoRepairEnabled(Boolean(body.enabled));
        sendJson(res, 200, {
          ok: true,
          autoSystem: autoSystemWeb.runSafeDiagnostics(),
        });
        return;
      }

      if (pathname === '/api/owner/auto-system/diagnose' && method === 'POST') {
        const auth = await requireOwner(req, res);
        if (!auth) return;
        const diagnostics = autoSystemWeb.runSafeDiagnostics();
        sendJson(res, 200, { ok: true, autoSystem: diagnostics });
        return;
      }

      // 11. Static Assets inside /web/public
      if (method === 'GET' && !pathname.startsWith('/api/')) {
        const normalized = path.normalize(pathname).replace(/^(\.\.[/\\])+/, '');
        const candidate = path.join(PUBLIC_DIR, normalized);
        if (
          candidate.startsWith(PUBLIC_DIR) &&
          fs.existsSync(candidate) &&
          fs.statSync(candidate).isFile()
        ) {
          const ext = path.extname(candidate).toLowerCase();
          applySecurityHeaders(res, false);
          res.writeHead(200, {
            'Content-Type': STATIC_MIME[ext] || 'application/octet-stream',
            'Cache-Control': 'public, max-age=3600',
          });
          fs.createReadStream(candidate).pipe(res);
          return;
        }
      }

      // 12. Multi-Route Website Pages & 404 Handling
      if (method === 'GET' && !pathname.startsWith('/api/')) {
        const isKnownRoute = VALID_ROUTES.includes(pathname);
        const statusCode = isKnownRoute ? 200 : 404;
        const siteMeta = await siteMetaLoader();
        const html = renderHtmlPage(pathname, siteMeta, statusCode);
        applySecurityHeaders(res, true);
        res.writeHead(statusCode, { 'Content-Type': 'text/html; charset=utf-8' });
        res.end(html);
        return;
      }

      sendJson(res, 404, {
        ok: false,
        code: 'NOT_FOUND',
        messageAr: 'المسار غير موجود.',
        messageEn: 'Endpoint not found.',
      });
    } catch (err) {
      const statusCode = Number(err.statusCode || 500);
      autoSystemWeb.recordRequest(pathname, statusCode, Date.now() - started);
      // Never leak stack traces or API keys to clients
      sendJson(res, statusCode, {
        ok: false,
        code: err.code || 'INTERNAL_ERROR',
        messageAr:
          statusCode === 503
            ? 'الخدمة غير مهيأة بعد على الخادم (تحقق من متغيرات البيئة).'
            : err.message || 'حدث خطأ غير متوقع في الخادم.',
        messageEn: err.message || 'Unexpected server error.',
      });
    } finally {
      autoSystemWeb.recordRequest(pathname, res.statusCode || 200, Date.now() - started);
    }
  });

  return server;
}

// Start standalone server only when executed directly
const __serverFile = fileURLToPath(import.meta.url);
const isMainModule =
  process.argv[1] && path.resolve(process.argv[1]) === path.resolve(__serverFile);

if (isMainModule) {
  const server = createMalikWebServer();
  server.listen(APP_CONFIG.port, () => {
    console.log(
      `${APP_CONFIG.platformTitle} running on http://localhost:${APP_CONFIG.port} (Project: ${APP_CONFIG.firebaseProjectId})`
    );
  });
}
