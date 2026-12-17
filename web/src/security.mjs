import { APP_CONFIG } from './config.mjs';

const API_KEY_REGEX = /AIza[0-9A-Za-z\-_]{20,}/g;
const GENERIC_KEY_REGEX = /\b(sk-[A-Za-z0-9\-_]{16,}|ghp_[A-Za-z0-9]{20,})/g;
const BEARER_REGEX = /(Bearer\s+)[A-Za-z0-9\-._~+/]+=*/gi;
const JWT_REGEX = /eyJ[A-Za-z0-9\-_]+\.eyJ[A-Za-z0-9\-_]+\.[A-Za-z0-9\-_]+/g;
const SECRET_PARAM_REGEX = /(api_?key|secret|password|token|private_?key)\s*[:=]\s*['"]?([^\s'"&;]+)['"]?/gi;

export function redactSecrets(input) {
  if (!input || typeof input !== 'string') return '';
  return input
    .replace(API_KEY_REGEX, '[REDACTED_KEY]')
    .replace(GENERIC_KEY_REGEX, '[REDACTED_SECRET]')
    .replace(BEARER_REGEX, '$1[REDACTED_TOKEN]')
    .replace(JWT_REGEX, '[REDACTED_JWT]')
    .replace(SECRET_PARAM_REGEX, '$1=[REDACTED]');
}

export function sanitizeText(value, maxLen = 4000) {
  if (typeof value !== 'string') return '';
  return value.replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, '').trim().slice(0, maxLen);
}

export function applySecurityHeaders(res, isHtml = false) {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
  res.setHeader('X-XSS-Protection', '0');
  if (isHtml) {
    res.setHeader(
      'Content-Security-Policy',
      "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com data:; img-src 'self' data: https:; connect-src 'self'; frame-ancestors 'none'; base-uri 'self';"
    );
  }
}

export class SlidingWindowRateLimiter {
  constructor(windowMs = 60_000, maxRequests = 90) {
    this.windowMs = windowMs;
    this.maxRequests = maxRequests;
    this.hits = new Map();
  }

  check(key) {
    const now = Date.now();
    const list = (this.hits.get(key) || []).filter((ts) => now - ts < this.windowMs);
    if (list.length >= this.maxRequests) {
      this.hits.set(key, list);
      return { allowed: false, remaining: 0 };
    }
    list.push(now);
    this.hits.set(key, list);
    return { allowed: true, remaining: this.maxRequests - list.length };
  }
}

export function isVerifiedOwner(authUser) {
  if (!authUser || !authUser.email) return false;
  return authUser.email.trim().toLowerCase() === APP_CONFIG.ownerEmail;
}

export function extractBearerToken(req) {
  const header = req.headers['authorization'] || '';
  if (typeof header === 'string' && header.toLowerCase().startsWith('bearer ')) {
    return header.slice(7).trim();
  }
  return '';
}

export function sendJson(res, statusCode, payload) {
  applySecurityHeaders(res, false);
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

export async function readJsonBody(req, maxBytes = 2_000_000) {
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    if (total > maxBytes) {
      const err = new Error('Payload too large');
      err.statusCode = 413;
      throw err;
    }
    chunks.push(chunk);
  }
  const raw = Buffer.concat(chunks).toString('utf8');
  if (!raw.trim()) return {};
  try {
    return JSON.parse(raw);
  } catch {
    const err = new Error('Invalid JSON body');
    err.statusCode = 400;
    throw err;
  }
}
