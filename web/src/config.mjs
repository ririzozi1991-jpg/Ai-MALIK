import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const WEB_ROOT = path.resolve(__dirname, '..');
export const PUBLIC_DIR = path.join(WEB_ROOT, 'public');
export const RELEASES_DIR = path.join(WEB_ROOT, 'releases');

// Load local .env automatically if present (without overriding existing env vars)
for (const envCandidate of [path.join(WEB_ROOT, '.env'), path.join(WEB_ROOT, '..', '.env')]) {
  if (fs.existsSync(envCandidate)) {
    const lines = fs.readFileSync(envCandidate, 'utf8').split(/\r?\n/);
    for (const rawLine of lines) {
      const line = rawLine.trim();
      if (!line || line.startsWith('#') || !line.includes('=')) continue;
      const eqIdx = line.indexOf('=');
      const key = line.slice(0, eqIdx).trim();
      let val = line.slice(eqIdx + 1).trim();
      if ((val.startsWith('"') && val.endsWith('"')) || (val.startsWith("'") && val.endsWith("'"))) {
        val = val.slice(1, -1);
      }
      if (key && !(key in process.env)) {
        process.env[key] = val;
      }
    }
  }
}

export const APP_CONFIG = {
  brandName: 'MALIK AI',
  platformTitle: 'MALIK AI — OFFICIAL PLATFORM',
  tagline: 'ONE AI. UNLIMITED POSSIBILITIES.',
  version: '1.0.0',
  minSupportedVersion: '1.0.0',
  firebaseProjectId: process.env.FIREBASE_PROJECT_ID || 'gen-lang-client-0909966817',
  firestoreDatabaseId:
    process.env.FIRESTORE_DATABASE_ID ||
    'ai-studio-android-malikai-da3faddb-e9fb-412b-816e-a35a67f5a098',
  ownerEmail: (process.env.OWNER_EMAIL || 'ririzozi1991@gmail.com').trim().toLowerCase(),
  publicBaseUrl: (process.env.PUBLIC_BASE_URL || 'http://localhost:3000').replace(/\/$/, ''),
  port: Number(process.env.PORT || 3000),
};

export function getFirebaseWebApiKey() {
  return (process.env.FIREBASE_WEB_API_KEY || '').trim();
}

export function getGeminiApiKey() {
  return (process.env.GEMINI_API_KEY || '').trim();
}

export function getApkStatus() {
  const localApkPath = path.join(RELEASES_DIR, 'malik-ai-release.apk');
  const externalUrl = (process.env.APK_DOWNLOAD_URL || '').trim();
  if (fs.existsSync(localApkPath)) {
    const stat = fs.statSync(localApkPath);
    const sizeMb = (stat.size / (1024 * 1024)).toFixed(1);
    return {
      apkAvailable: true,
      downloadUrl: '/download/malik-ai-release.apk',
      size: `${sizeMb} MB`,
      releaseDate: stat.mtime.toISOString().slice(0, 10),
      source: 'local_signed_release',
    };
  }
  if (externalUrl && /^https:\/\/.+/.test(externalUrl)) {
    return {
      apkAvailable: true,
      downloadUrl: externalUrl,
      size: 'Verified Release',
      releaseDate: '2026-12-16',
      source: 'official_https_release',
    };
  }
  return {
    apkAvailable: false,
    downloadUrl: '',
    size: '—',
    releaseDate: 'COMING SOON',
    source: 'not_published',
  };
}
