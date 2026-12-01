import { hostname } from 'node:os';
import { randomBytes } from 'node:crypto';

/** Everything comes from environment variables so the MCP host config, the runner and launchd agree. */
export interface Config {
  /** Path to the Firebase service-account key. Only lives on the Mac. */
  keyPath: string | undefined;
  projectId: string | undefined;
  /** `users/{uid}` to work on. When unset and exactly one user exists, that one is used. */
  uid: string | undefined;
  batchSize: number;
  leaseMinutes: number;
  /** Day boundaries for `stats/{yyyy-mm-dd}`. */
  timeZone: string;
}

function int(name: string, fallback: number, min: number, max: number): number {
  const raw = process.env[name];
  if (raw === undefined || raw === '') return fallback;
  const n = Number(raw);
  if (!Number.isInteger(n) || n < min || n > max) throw new Error(`${name} must be a whole number from ${min} to ${max}, got "${raw}"`);
  return n;
}

export function loadConfig(env = process.env): Config {
  return {
    keyPath: env.ECHO_SERVICE_ACCOUNT || env.GOOGLE_APPLICATION_CREDENTIALS || undefined,
    projectId: env.ECHO_FIREBASE_PROJECT || undefined,
    uid: env.ECHO_UID || undefined,
    batchSize: int('ECHO_BATCH_SIZE', 10, 1, 50),
    leaseMinutes: int('ECHO_LEASE_MINUTES', 15, 1, 240),
    timeZone: env.ECHO_TIMEZONE || Intl.DateTimeFormat().resolvedOptions().timeZone,
  };
}

/** Names this process in `lease.by`, so a lease from another run is never mistaken for ours. */
export function newLeaseOwner(kind: string): string {
  return `${kind}@${hostname()}:${process.pid}:${randomBytes(3).toString('hex')}`;
}
