import { describe, expect, it } from 'vitest';
import { entry, newUid, seed, store } from './helpers.ts';

const ok = { minimal: 'hello there friend', issues: [], score: 100 };
const meta = { model: 'test', promptVersion: 'v' };

describe('leases', () => {
  it('returns the oldest pending entries and leases them', async () => {
    const uid = newUid();
    const ids = await seed(uid, Array.from({ length: 5 }, (_, i) => ({ text: `message number ${i} here` })));
    const got = await store(uid).leasePending(3);
    expect(got.map((g) => g.id)).toEqual(ids.slice(0, 3));
    expect(got[0]).toMatchObject({ text: 'message number 0 here', appName: 'WhatsApp', autocorrections: [{ typed: 'teh', corrected: 'the' }] });
    const e = await entry(uid, ids[0]!);
    expect(e.status).toBe('processing');
    expect(e.lease.by).toBe('test-owner');
    expect(e.lease.until.toMillis() - Date.now()).toBeGreaterThan(14 * 60_000);
    // Already leased: the next call gets the rest.
    expect((await store(uid, 'other').leasePending(10)).map((g) => g.id)).toEqual(ids.slice(3));
  });

  it('two parallel runs never get the same entry', async () => {
    const uid = newUid();
    await seed(uid, Array.from({ length: 40 }, (_, i) => ({ text: `parallel message ${i}` })));
    const runs = ['a', 'b', 'c', 'd'].map((o) => store(uid, `run-${o}`));
    const results = await Promise.all(runs.flatMap((s) => [s.leasePending(10), s.leasePending(10)]));
    const all = results.flat().map((e) => e.id);
    expect(new Set(all).size).toBe(all.length);
    expect(all.length).toBe(40);
  });

  it('picks up an entry whose lease ran out, and the old holder can no longer save it', async () => {
    const uid = newUid();
    const [id] = await seed(uid, [{ text: 'hello there friend' }]);
    let now = Date.now();
    const clock = () => new Date(now);
    const crashed = store(uid, 'crashed', { now: clock });
    expect(await crashed.leasePending(5)).toHaveLength(1);
    const fresh = store(uid, 'fresh', { now: clock });
    expect(await fresh.leasePending(5)).toHaveLength(0);
    await expect(fresh.saveCorrection(id!, ok, meta)).rejects.toThrow(/leased by another run/);

    now += 16 * 60_000;
    expect((await fresh.leasePending(5)).map((e) => e.id)).toEqual([id]);
    await expect(crashed.saveCorrection(id!, ok, meta)).rejects.toThrow(/leased by another run/);
    await fresh.saveCorrection(id!, ok, meta);
    expect((await entry(uid, id!)).status).toBe('corrected');
    expect((await entry(uid, id!)).lease).toBeUndefined();
  });

  it('filters by source and skips corrected entries', async () => {
    const uid = newUid();
    const ids = await seed(uid, [{ text: 'from the mac', source: 'mac' }, { text: 'from the phone' }, { text: 'done already', status: 'corrected' }]);
    expect((await store(uid).leasePending(10, 'mac')).map((e) => e.id)).toEqual([ids[0]]);
    expect((await store(uid, 'x').leasePending(10)).map((e) => e.id)).toEqual([ids[1]]);
  });

  it('hands leases back', async () => {
    const uid = newUid();
    const [id] = await seed(uid, [{ text: 'give it back please' }]);
    const s = store(uid);
    await s.leasePending(1);
    await store(uid, 'someone-else').releaseLeases([id!]); // not theirs: no change
    expect((await entry(uid, id!)).status).toBe('processing');
    await s.releaseLeases([id!]);
    expect(await entry(uid, id!)).toMatchObject({ status: 'pending' });
  });
});
