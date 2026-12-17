import assert from 'node:assert/strict';
import test from 'node:test';
import { createMalikWebServer } from '../src/server.mjs';
import { VALID_ROUTES } from '../src/seoPages.mjs';
import { redactSecrets, sanitizeText, SlidingWindowRateLimiter } from '../src/security.mjs';
import { autoSystemWeb } from '../src/autoSystemWeb.mjs';

async function startTestServer(deps = {}) {
  const server = createMalikWebServer(deps);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const address = server.address();
  const baseUrl = `http://127.0.0.1:${address.port}`;
  return {
    baseUrl,
    close: () => new Promise((resolve) => server.close(resolve)),
  };
}

test('1. All 15 official website routes render HTTP 200 with RTL SEO metadata & CSP', async () => {
  const { baseUrl, close } = await startTestServer();
  try {
    assert.equal(VALID_ROUTES.length, 15);
    for (const route of VALID_ROUTES) {
      const res = await fetch(`${baseUrl}${route}`);
      assert.equal(res.status, 200, `Expected 200 for ${route}`);
      assert.ok(res.headers.get('content-security-policy'), `CSP missing on ${route}`);
      assert.equal(res.headers.get('x-frame-options'), 'DENY');
      assert.equal(res.headers.get('x-content-type-options'), 'nosniff');
      const html = await res.text();
      assert.ok(html.includes('<title>'), `Missing title on ${route}`);
      assert.ok(html.includes('name="description"'), `Missing meta description on ${route}`);
      assert.ok(html.includes('dir="rtl"'), `Missing RTL dir on ${route}`);
      assert.ok(html.includes('src="/app.js"'), `Missing app.js bundle on ${route}`);
    }
  } finally {
    await close();
  }
});

test('2. Unknown routes return proper HTTP 404 page and SEO endpoints return valid output', async () => {
  const { baseUrl, close } = await startTestServer();
  try {
    const notFound = await fetch(`${baseUrl}/non-existent-route-xyz`);
    assert.equal(notFound.status, 404);
    const html404 = await notFound.text();
    assert.ok(html404.includes('404'));

    const sitemap = await fetch(`${baseUrl}/sitemap.xml`);
    assert.equal(sitemap.status, 200);
    const xml = await sitemap.text();
    assert.ok(xml.includes('<urlset'));
    assert.ok(xml.includes('/download'));
    assert.ok(!xml.includes('/owner'));

    const robots = await fetch(`${baseUrl}/robots.txt`);
    assert.equal(robots.status, 200);
    const txt = await robots.text();
    assert.ok(txt.includes('Disallow: /owner'));
    assert.ok(txt.includes('Disallow: /api/'));
  } finally {
    await close();
  }
});

test('3. Static assets load cleanly (app.js, styles.css, i18n.js, markdown.js, logo.svg)', async () => {
  const { baseUrl, close } = await startTestServer();
  try {
    for (const asset of ['/styles.css', '/app.js', '/i18n.js', '/markdown.js', '/assets/malik-ai-logo.svg']) {
      const res = await fetch(`${baseUrl}${asset}`);
      assert.equal(res.status, 200, `Asset failed: ${asset}`);
      const body = await res.text();
      assert.ok(body.length > 50, `Empty asset: ${asset}`);
    }
  } finally {
    await close();
  }
});

test('4. Public health & metadata report truthful unconfigured states & COMING SOON APK status', async () => {
  const { baseUrl, close } = await startTestServer();
  try {
    const healthRes = await fetch(`${baseUrl}/api/health`);
    assert.equal(healthRes.status, 200);
    const health = await healthRes.json();
    assert.equal(health.ok, true);
    assert.equal(health.services.sharedProjectId, 'gen-lang-client-0909966817');
    assert.equal(health.services.apkAvailable, false);

    const apkRes = await fetch(`${baseUrl}/download/malik-ai-release.apk`);
    assert.equal(apkRes.status, 404);
    const apkJson = await apkRes.json();
    assert.equal(apkJson.status, 'COMING_SOON');
  } finally {
    await close();
  }
});

test('5. Security: Secret redaction, sanitization, and rate limiting prevent leaks & abuse', async () => {
  const sampleSecret = 'Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxIn0.abc AIzaSyDummyKey12345678901234567';
  const redacted = redactSecrets(sampleSecret);
  assert.ok(!redacted.includes('AIzaSy'));
  assert.ok(!redacted.includes('eyJhbGciOi'));
  assert.equal(sanitizeText('  hello\u0000world  ', 20), 'helloworld');

  const limiter = new SlidingWindowRateLimiter(60_000, 2);
  assert.equal(limiter.check('1.2.3.4').allowed, true);
  assert.equal(limiter.check('1.2.3.4').allowed, true);
  assert.equal(limiter.check('1.2.3.4').allowed, false);
});

test('6. Auth, Chat & Studios reject unauthenticated callers cleanly & report 503 when GEMINI_API_KEY missing', async () => {
  const { baseUrl, close } = await startTestServer({
    verifyFirebaseIdToken: async (token) =>
      token === 'user-token' ? { uid: 'u1', email: 'user@example.com', displayName: 'User' } : null,
  });
  try {
    // Unauthenticated rejected with 401
    const unauthChat = await fetch(`${baseUrl}/api/chat`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ prompt: 'hello' }),
    });
    assert.equal(unauthChat.status, 401);

    // Authenticated without GEMINI_API_KEY returns honest 503 setup notice (no fake AI reply!)
    const prevKey = process.env.GEMINI_API_KEY;
    delete process.env.GEMINI_API_KEY;
    const chatRes = await fetch(`${baseUrl}/api/chat`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: 'Bearer user-token',
      },
      body: JSON.stringify({ prompt: 'hello' }),
    });
    if (prevKey !== undefined) process.env.GEMINI_API_KEY = prevKey;
    assert.equal(chatRes.status, 503);
    const chatJson = await chatRes.json();
    assert.equal(chatJson.code, 'BACKEND_AI_NOT_CONFIGURED');

    // Invalid studio rejected with 400
    const badStudio = await fetch(`${baseUrl}/api/studios/generate`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: 'Bearer user-token',
      },
      body: JSON.stringify({ studioMode: 'unknown_mode', prompt: 'test' }),
    });
    assert.equal(badStudio.status, 400);
  } finally {
    await close();
  }
});

test('7. Server-verified Owner authorization: blocks unauthenticated & normal users, allows verified Owner only', async () => {
  const { baseUrl, close } = await startTestServer({
    verifyFirebaseIdToken: async (token) => {
      if (token === 'alice-token') {
        return { uid: 'alice', email: 'alice@example.com', displayName: 'Alice' };
      }
      if (token === 'owner-token') {
        return { uid: 'owner1', email: 'ririzozi1991@gmail.com', displayName: 'Malik Owner' };
      }
      return null;
    },
  });

  try {
    // 1. Unauthenticated -> 401
    const noAuth = await fetch(`${baseUrl}/api/owner/dashboard`);
    assert.equal(noAuth.status, 401);

    // 2. Normal user -> 403
    const aliceRes = await fetch(`${baseUrl}/api/owner/dashboard`, {
      headers: { Authorization: 'Bearer alice-token' },
    });
    assert.equal(aliceRes.status, 403);

    // 3. Verified Owner -> 200 + full diagnostics + kill switch toggle
    const ownerRes = await fetch(`${baseUrl}/api/owner/dashboard`, {
      headers: { Authorization: 'Bearer owner-token' },
    });
    assert.equal(ownerRes.status, 200);
    const dash = await ownerRes.json();
    assert.equal(dash.ownerEmail, 'ririzozi1991@gmail.com');
    assert.ok(dash.autoSystem);

    const toggleRes = await fetch(`${baseUrl}/api/owner/auto-system/toggle`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: 'Bearer owner-token',
      },
      body: JSON.stringify({ enabled: false }),
    });
    assert.equal(toggleRes.status, 200);
    const toggled = await toggleRes.json();
    assert.equal(toggled.autoSystem.autoRepairEnabled, false);

    // Re-enable for cleanliness
    autoSystemWeb.setAutoRepairEnabled(true);
  } finally {
    await close();
  }
});

test('8. Input validation & error handling never leak stack traces', async () => {
  const { baseUrl, close } = await startTestServer({
    verifyFirebaseIdToken: async () => {
      const err = new Error('Simulated internal error');
      err.stack = 'Error: Simulated\n at /secret/internal/path.js:99';
      throw err;
    },
  });
  try {
    const res = await fetch(`${baseUrl}/api/account/me`, {
      headers: { Authorization: 'Bearer bad-token' },
    });
    const text = await res.text();
    assert.equal(res.status, 401);
    assert.ok(!text.includes('/secret/internal/path.js'));
  } finally {
    await close();
  }
});
