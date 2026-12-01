import { loadConfig, newLeaseOwner, type Config } from './config.ts';
import { openFirestore, resolveUid } from './firebase.ts';
import { EchoStore } from './store.ts';

/** Opens the store once and shares it; a failed open is retried on the next call. */
export function lazyStore(kind: string, config: Config = loadConfig()): () => Promise<EchoStore> {
  const owner = newLeaseOwner(kind);
  let pending: Promise<EchoStore> | undefined;
  return () => {
    pending ??= (async () => {
      const db = openFirestore(config);
      const uid = await resolveUid(db, config);
      return new EchoStore(db, { uid, owner, leaseMinutes: config.leaseMinutes, timeZone: config.timeZone });
    })().catch((e) => {
      pending = undefined;
      throw e;
    });
    return pending;
  };
}
