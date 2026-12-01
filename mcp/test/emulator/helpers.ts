import { randomUUID } from 'node:crypto';
import { Timestamp } from 'firebase-admin/firestore';
import { loadConfig } from '../../core/config.ts';
import { openFirestore } from '../../core/firebase.ts';
import { EchoStore } from '../../core/store.ts';

if (!process.env.FIRESTORE_EMULATOR_HOST) {
  throw new Error('These tests need the Firestore emulator. Run `npm test` (it starts the emulator).');
}

export const db = openFirestore({ ...loadConfig(), projectId: 'demo-echo' });
export const TZ = 'Asia/Kolkata';

/** Each test gets its own user so files can run in parallel. */
export function newUid(): string {
  return `test-${randomUUID().slice(0, 8)}`;
}

export function store(uid: string, owner = 'test-owner', extra: { now?: () => Date; leaseMinutes?: number } = {}): EchoStore {
  return new EchoStore(db, { uid, owner, leaseMinutes: extra.leaseMinutes ?? 15, timeZone: TZ, now: extra.now });
}

export interface Seed {
  id?: string;
  text: string;
  createdAt?: Date;
  source?: string;
  status?: string;
}

export async function seed(uid: string, entries: Seed[]): Promise<string[]> {
  const batch = db.batch();
  const base = Date.parse('2026-11-20T06:00:00Z');
  const ids = entries.map((e, i) => {
    const id = e.id ?? `e${String(i).padStart(3, '0')}-${randomUUID().slice(0, 4)}`;
    batch.set(db.doc(`users/${uid}/entries/${id}`), {
      text: e.text,
      source: e.source ?? 'android',
      appId: 'com.whatsapp',
      appName: 'WhatsApp',
      device: 'Pixel',
      createdAt: Timestamp.fromDate(e.createdAt ?? new Date(base + i * 60_000)),
      wordCount: e.text.trim().split(/\s+/).length,
      englishScore: 0.95,
      hash: id,
      status: e.status ?? 'pending',
      typingStats: { backspaces: 1, swipedWords: 0, tappedWords: 3, durationMs: 4000 },
      autocorrections: [{ typed: 'teh', corrected: 'the' }],
      captureMethod: 'field-read',
    });
    return id;
  });
  await batch.commit();
  return ids;
}

export const entry = (uid: string, id: string) => db.doc(`users/${uid}/entries/${id}`).get().then((s) => s.data()!);
export const doc = (path: string) => db.doc(path).get();
