import { APP_CONFIG, getApkStatus, getFirebaseWebApiKey } from './config.mjs';
import { autoSystemWeb } from './autoSystemWeb.mjs';

const IDENTITY_BASE = 'https://identitytoolkit.googleapis.com/v1';

function firestoreBaseUrl() {
  return `https://firestore.googleapis.com/v1/projects/${APP_CONFIG.firebaseProjectId}/databases/${APP_CONFIG.firestoreDatabaseId}/documents`;
}

export function isFirebaseAuthConfigured() {
  return Boolean(getFirebaseWebApiKey());
}

export function toFirestoreValue(val) {
  if (val === null || val === undefined) return { nullValue: null };
  if (typeof val === 'boolean') return { booleanValue: val };
  if (typeof val === 'number') {
    if (Number.isInteger(val)) return { integerValue: String(val) };
    return { doubleValue: val };
  }
  if (val instanceof Date) return { timestampValue: val.toISOString() };
  if (typeof val === 'string') return { stringValue: val };
  if (Array.isArray(val)) return { arrayValue: { values: val.map(toFirestoreValue) } };
  if (typeof val === 'object') {
    const fields = {};
    for (const [k, v] of Object.entries(val)) {
      fields[k] = toFirestoreValue(v);
    }
    return { mapValue: { fields } };
  }
  return { stringValue: String(val) };
}

export function fromFirestoreFields(fields = {}) {
  const out = {};
  for (const [k, v] of Object.entries(fields)) {
    out[k] = fromFirestoreValue(v);
  }
  return out;
}

function fromFirestoreValue(v) {
  if (!v || typeof v !== 'object') return null;
  if ('stringValue' in v) return v.stringValue;
  if ('integerValue' in v) return Number(v.integerValue);
  if ('doubleValue' in v) return Number(v.doubleValue);
  if ('booleanValue' in v) return Boolean(v.booleanValue);
  if ('timestampValue' in v) return v.timestampValue;
  if ('nullValue' in v) return null;
  if ('arrayValue' in v) return (v.arrayValue.values || []).map(fromFirestoreValue);
  if ('mapValue' in v) return fromFirestoreFields(v.mapValue.fields || {});
  return null;
}

export function docIdFromName(name = '') {
  const parts = String(name).split('/');
  return parts[parts.length - 1] || '';
}

export async function firebaseAuthRequest(endpoint, body) {
  const apiKey = getFirebaseWebApiKey();
  if (!apiKey) {
    const err = new Error('FIREBASE_WEB_API_KEY is not configured on the website server.');
    err.code = 'FIREBASE_WEB_API_KEY_REQUIRED';
    err.statusCode = 503;
    throw err;
  }
  const res = await fetch(`${IDENTITY_BASE}/${endpoint}?key=${encodeURIComponent(apiKey)}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  const data = await res.json();
  if (!res.ok) {
    const message = data?.error?.message || 'AUTHENTICATION_FAILED';
    const err = new Error(message);
    err.statusCode = 401;
    err.code = message;
    autoSystemWeb.recordError('AUTH', 'MEDIUM', 'Firebase Auth failed', message);
    throw err;
  }
  return data;
}

export async function verifyFirebaseIdToken(idToken) {
  if (!idToken) return null;
  const data = await firebaseAuthRequest('accounts:lookup', { idToken });
  const user = data?.users?.[0];
  if (!user) return null;
  return {
    uid: user.localId,
    email: user.email || '',
    displayName: user.displayName || '',
    photoUrl: user.photoUrl || '',
    emailVerified: Boolean(user.emailVerified),
  };
}

export async function firestoreGet(docPath, idToken = '') {
  const headers = {};
  if (idToken) headers['Authorization'] = `Bearer ${idToken}`;
  const res = await fetch(`${firestoreBaseUrl()}/${docPath}`, { headers });
  if (res.status === 404) return null;
  const data = await res.json();
  if (!res.ok) {
    const msg = data?.error?.message || `Firestore GET error (${res.status})`;
    const err = new Error(msg);
    err.statusCode = res.status;
    throw err;
  }
  return { id: docIdFromName(data.name), ...fromFirestoreFields(data.fields) };
}

export async function firestoreList(collectionPath, idToken, pageSize = 50) {
  const headers = {};
  if (idToken) headers['Authorization'] = `Bearer ${idToken}`;
  const res = await fetch(`${firestoreBaseUrl()}/${collectionPath}?pageSize=${pageSize}`, { headers });
  if (res.status === 404) return [];
  const data = await res.json();
  if (!res.ok) {
    const msg = data?.error?.message || `Firestore LIST error (${res.status})`;
    const err = new Error(msg);
    err.statusCode = res.status;
    throw err;
  }
  return (data.documents || []).map((doc) => ({
    id: docIdFromName(doc.name),
    ...fromFirestoreFields(doc.fields),
  }));
}

export async function firestoreSet(docPath, obj, idToken) {
  const fields = {};
  for (const [k, v] of Object.entries(obj)) {
    fields[k] = toFirestoreValue(v);
  }
  const res = await fetch(`${firestoreBaseUrl()}/${docPath}`, {
    method: 'PATCH',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${idToken}`,
    },
    body: JSON.stringify({ fields }),
  });
  const data = await res.json();
  if (!res.ok) {
    const msg = data?.error?.message || `Firestore WRITE error (${res.status})`;
    const err = new Error(msg);
    err.statusCode = res.status;
    throw err;
  }
  return { id: docIdFromName(data.name), ...fromFirestoreFields(data.fields) };
}

export async function firestoreCreate(collectionPath, docId, obj, idToken) {
  const fields = {};
  for (const [k, v] of Object.entries(obj)) {
    fields[k] = toFirestoreValue(v);
  }
  const query = docId ? `?documentId=${encodeURIComponent(docId)}` : '';
  const res = await fetch(`${firestoreBaseUrl()}/${collectionPath}${query}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${idToken}`,
    },
    body: JSON.stringify({ fields }),
  });
  const data = await res.json();
  if (!res.ok) {
    const msg = data?.error?.message || `Firestore CREATE error (${res.status})`;
    const err = new Error(msg);
    err.statusCode = res.status;
    throw err;
  }
  return { id: docIdFromName(data.name), ...fromFirestoreFields(data.fields) };
}

export async function firestoreDelete(docPath, idToken) {
  const res = await fetch(`${firestoreBaseUrl()}/${docPath}`, {
    method: 'DELETE',
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (!res.ok && res.status !== 404) {
    const data = await res.json().catch(() => ({}));
    const err = new Error(data?.error?.message || `Firestore DELETE error (${res.status})`);
    err.statusCode = res.status;
    throw err;
  }
  return true;
}

export function getDefaultPublicSiteMeta() {
  const apk = getApkStatus();
  return {
    heroTitleAr: 'MALIK AI — عالمك الإبداعي في منصة واحدة',
    heroTitleEn: 'Your AI. Your Creative World.',
    heroSubtitleAr:
      'مساعد ذكاء اصطناعي واحد يجمع المحادثة والبرمجة والإبداع وصناعة المحتوى والمشاريع في منصة واحدة.',
    heroSubtitleEn:
      'One unified AI assistant combining chat, software engineering, creative studios, and project workspace in a single platform.',
    announcementAr: '',
    announcementEn: '',
    latestVersion: APP_CONFIG.version,
    apkAvailable: apk.apkAvailable,
    apkDownloadUrl: apk.downloadUrl,
    apkSize: apk.size,
    apkReleaseDate: apk.releaseDate,
    updateFeatures: 'نظام MALIK AUTO SYSTEM للمراقبة والإصلاح الذاتي، وتكامل الموقع الرسمي مع التطبيق',
    updateFixes: 'تحسين استقرار المزامنة، حماية صلاحيات المالك على الخادم، ومعالجة أخطاء الجلسات',
    updatePerfImprovements: 'تبديل تلقائي ذكي للمحركات وتقليل زمن الاستجابة',
    imageCost: 5,
    videoCost: 15,
    musicCost: 8,
    gameCost: 12,
    robloxCost: 12,
    chatCost: 1,
    imageStudioEnabled: true,
    videoStudioEnabled: true,
    musicStudioEnabled: true,
    gameStudioEnabled: true,
    robloxStudioEnabled: true,
    designStudioEnabled: true,
    source: 'default_baseline',
  };
}

export async function loadPublicSiteMeta() {
  const baseline = getDefaultPublicSiteMeta();
  try {
    const remote = await firestoreGet('public_content/site_meta');
    if (remote) {
      const localApk = getApkStatus();
      // Never advertise an APK download unless either a real local signed APK exists or Owner explicitly configured a verified https URL
      const hasValidRemoteApk =
        Boolean(remote.apkAvailable) &&
        typeof remote.apkDownloadUrl === 'string' &&
        /^https:\/\/.+/.test(remote.apkDownloadUrl);
      return {
        ...baseline,
        ...remote,
        apkAvailable: localApk.apkAvailable || hasValidRemoteApk,
        apkDownloadUrl: localApk.apkAvailable
          ? localApk.downloadUrl
          : hasValidRemoteApk
            ? remote.apkDownloadUrl
            : '',
        apkSize: localApk.apkAvailable ? localApk.size : remote.apkSize || baseline.apkSize,
        apkReleaseDate: localApk.apkAvailable
          ? localApk.releaseDate
          : remote.apkReleaseDate || baseline.apkReleaseDate,
        source: 'firestore_shared_live',
      };
    }
  } catch {
    // Graceful fallback if public_content/site_meta hasn't been initialized yet
  }
  return baseline;
}
