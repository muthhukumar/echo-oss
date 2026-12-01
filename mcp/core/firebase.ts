import { readFileSync } from 'node:fs';
import { cert, getApps, initializeApp, type App } from 'firebase-admin/app';
import { getFirestore, type Firestore } from 'firebase-admin/firestore';
import type { Config } from './config.ts';

/**
 * Opens Firestore with the Admin SDK. With FIRESTORE_EMULATOR_HOST set (tests), no key is needed.
 */
export function openFirestore(config: Config): Firestore {
  let app: App;
  const existing = getApps()[0];
  if (existing) {
    app = existing;
  } else if (process.env.FIRESTORE_EMULATOR_HOST) {
    app = initializeApp({ projectId: config.projectId ?? 'demo-echo' });
  } else {
    if (!config.keyPath) {
      throw new Error('Set ECHO_SERVICE_ACCOUNT to the path of the Firebase service-account key (see mcp/README.md).');
    }
    let key: { project_id?: string };
    try {
      key = JSON.parse(readFileSync(config.keyPath, 'utf8'));
    } catch (e) {
      throw new Error(`Could not read the service-account key at ${config.keyPath}: ${(e as Error).message}`);
    }
    app = initializeApp({ credential: cert(key as Parameters<typeof cert>[0]), projectId: config.projectId ?? key.project_id });
  }
  const db = getFirestore(app);
  try {
    db.settings({ ignoreUndefinedProperties: true });
  } catch {
    // settings() can only be called once per instance; a second open reuses the first.
  }
  return db;
}

/** The single user this server works for: ECHO_UID, or the only `users/*` document when unset. */
export async function resolveUid(db: Firestore, config: Config): Promise<string> {
  if (config.uid) return config.uid;
  // listDocuments also finds users/{uid} that only exist as a parent of subcollections.
  const users = await db.collection('users').listDocuments();
  if (users.length === 1) return users[0]!.id;
  if (users.length === 0) throw new Error('No users in Firestore yet. Sign in on the phone first, or set ECHO_UID.');
  throw new Error(`Found ${users.length} users; set ECHO_UID to one of: ${users.map((u) => u.id).join(', ')}`);
}
