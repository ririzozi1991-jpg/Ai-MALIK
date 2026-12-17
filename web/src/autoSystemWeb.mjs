import { redactSecrets } from './security.mjs';

const MAX_LOGS = 60;

class AutoSystemWebMonitor {
  constructor() {
    this.startedAt = Date.now();
    this.autoRepairEnabled = true;
    this.totalRequests = 0;
    this.errorCount = 0;
    this.authFailures = 0;
    this.uploadFailures = 0;
    this.latencies = [];
    this.logs = [];
    this.snapshots = [];
  }

  recordRequest(pathname, statusCode, latencyMs) {
    this.totalRequests += 1;
    if (this.latencies.length >= 100) this.latencies.shift();
    this.latencies.push(latencyMs);

    if (statusCode >= 500) {
      this.errorCount += 1;
      this.addLog('CRITICAL', 'BACKEND_HTTP', `Server error ${statusCode} on ${pathname}`, 'OPEN');
    } else if (statusCode === 401 || statusCode === 403) {
      this.authFailures += 1;
    }
  }

  recordError(subsystem, severity, title, details) {
    this.errorCount += 1;
    if (subsystem === 'FILE_UPLOAD') this.uploadFailures += 1;
    if (subsystem === 'AUTH') this.authFailures += 1;
    const safeDetails = redactSecrets(String(details || ''));
    this.addLog(severity, subsystem, `${title}: ${safeDetails}`, 'OPEN');
  }

  addLog(severity, subsystem, message, status = 'INFO') {
    const entry = {
      id: `weblog_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
      severity,
      subsystem,
      message: redactSecrets(message).slice(0, 500),
      status,
      timestamp: new Date().toISOString(),
    };
    this.logs.unshift(entry);
    if (this.logs.length > MAX_LOGS) this.logs.length = MAX_LOGS;
    return entry;
  }

  createSnapshot(label, payload) {
    const snap = {
      id: `websnap_${Date.now()}`,
      label,
      payload: structuredClone(payload),
      createdAt: new Date().toISOString(),
    };
    this.snapshots.unshift(snap);
    if (this.snapshots.length > 10) this.snapshots.length = 10;
    this.addLog('LOW', 'BACKUP', `Snapshot created: ${snap.id} (${label})`, 'FIXED_VERIFIED');
    return snap;
  }

  setAutoRepairEnabled(enabled) {
    this.autoRepairEnabled = Boolean(enabled);
    this.addLog(
      'MEDIUM',
      'SAFETY_KILL_SWITCH',
      enabled ? 'Auto-repair re-enabled by Owner' : 'Auto-repair halted via Owner Kill Switch',
      'INFO'
    );
  }

  runSafeDiagnostics() {
    const mem = process.memoryUsage();
    const heapMb = Math.round(mem.heapUsed / (1024 * 1024));
    const rssMb = Math.round(mem.rss / (1024 * 1024));
    const avgLatencyMs =
      this.latencies.length > 0
        ? Math.round(this.latencies.reduce((a, b) => a + b, 0) / this.latencies.length)
        : 0;

    if (this.autoRepairEnabled && this.latencies.length > 90) {
      this.latencies = this.latencies.slice(-30);
      this.addLog('LOW', 'MEMORY_RELIEF', 'Trimmed latency ring buffer safely', 'FIXED_VERIFIED');
    }

    return {
      status: this.errorCount > 10 ? 'DEGRADED' : 'HEALTHY',
      autoRepairEnabled: this.autoRepairEnabled,
      uptimeSec: Math.round((Date.now() - this.startedAt) / 1000),
      totalRequests: this.totalRequests,
      errorCount: this.errorCount,
      authFailures: this.authFailures,
      uploadFailures: this.uploadFailures,
      avgLatencyMs,
      heapUsedMb: heapMb,
      rssMb,
      snapshotsCount: this.snapshots.length,
      recentLogs: this.logs.slice(0, 20),
    };
  }
}

export const autoSystemWeb = new AutoSystemWebMonitor();
