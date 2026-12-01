import { FieldPath, FieldValue, Timestamp, type DocumentData, type DocumentReference, type Firestore, type Query, type QueryDocumentSnapshot, type Transaction } from 'firebase-admin/firestore';
import { createHash } from 'node:crypto';
import { checkCorrection, checkDrills, drillKey, formatErrors, type Correction, type CorrectionInput, type Issue } from './validate.ts';
import { addDays, dateKey, parseWhen, startOfDay, weekStart } from './dates.ts';
import { isTag, TAG_IDS } from './taxonomy.ts';

/** A problem the caller (usually the model) can fix. Tools return it as an error result, not a crash. */
export class EchoError extends Error {}

/** The correction itself was wrong (schema, tags, spans). A retry with the same entry can fix it. */
export class InvalidOutput extends EchoError {}

export interface StoreOptions {
  uid: string;
  /** `lease.by` for this process. */
  owner: string;
  leaseMinutes: number;
  timeZone: string;
  now?: () => Date;
}

export interface PendingEntry {
  id: string;
  text: string;
  appName: string | null;
  createdAt: string;
  autocorrections: { typed: string; corrected: string }[];
}

export interface SaveMeta {
  model: string;
  promptVersion: string;
}

export interface SaveResult {
  entryId: string;
  status: 'corrected';
  tags: string[];
  cardsCreated: string[];
}

const CLAIMABLE = ['pending', 'processing'];
const PAGE = 50;
const MAX_PAGES = 20;

export class EchoStore {
  readonly db: Firestore;
  readonly opts: StoreOptions;
  private readonly now: () => Date;

  constructor(db: Firestore, opts: StoreOptions) {
    this.db = db;
    this.opts = opts;
    this.now = opts.now ?? (() => new Date());
  }

  get user(): DocumentReference { return this.db.collection('users').doc(this.opts.uid); }
  get entries() { return this.user.collection('entries'); }
  private dayKey(d: Date) { return dateKey(d, this.opts.timeZone); }

  // ---- leases ----

  /** Who may write this entry now: a pending entry, our own lease, or a lease that ran out. */
  private leaseProblem(id: string, e: DocumentData): string | null {
    const status = e.status as string;
    if (status === 'corrected') return `Entry ${id} is already corrected.`;
    if (status === 'skipped') return `Entry ${id} was skipped.`;
    if (status === 'processing') {
      const until = (e.lease?.until as Timestamp | undefined)?.toDate();
      const mine = e.lease?.by === this.opts.owner;
      if (!mine && until && until > this.now()) return `Entry ${id} is leased by another run until ${until.toISOString()}. Leave it.`;
    }
    if (status !== 'pending' && status !== 'processing' && status !== 'error') return `Entry ${id} has status "${status}" and cannot be changed.`;
    return null;
  }

  /**
   * Returns up to `limit` entries and leases each one to this process for `leaseMinutes`, oldest
   * first. Each claim is conditional on the entry being unchanged since the query, so two runs never
   * get the same entry. Entries whose lease ran out (a crashed run) are picked up again.
   */
  async leasePending(limit: number, source?: string): Promise<PendingEntry[]> {
    const out: PendingEntry[] = [];
    let cursor: QueryDocumentSnapshot | undefined;
    for (let page = 0; page < MAX_PAGES && out.length < limit; page++) {
      let q = this.entries.where('status', 'in', CLAIMABLE).orderBy('createdAt').limit(PAGE);
      if (cursor) q = q.startAfter(cursor);
      const snap = await q.get();
      if (snap.empty) break;
      cursor = snap.docs[snap.docs.length - 1];
      for (const doc of snap.docs) {
        if (out.length >= limit) break;
        const d = doc.data();
        if (source && d.source !== source) continue;
        const until = (d.lease?.until as Timestamp | undefined)?.toDate();
        if (d.status === 'processing' && until && until > this.now()) continue;
        const claimed = await this.claim(doc);
        if (claimed) out.push(claimed);
      }
      if (snap.size < PAGE) break;
    }
    return out;
  }

  /**
   * Optimistic claim: the update only applies if the entry is unchanged since we read it
   * (`lastUpdateTime` precondition). If another run claimed it first, the write fails at once with
   * FAILED_PRECONDITION and we move on; no locks, so parallel runs never wait on each other.
   */
  private async claim(doc: QueryDocumentSnapshot): Promise<PendingEntry | null> {
    const e = doc.data();
    const now = this.now();
    try {
      await doc.ref.update(
        { status: 'processing', lease: { by: this.opts.owner, until: Timestamp.fromMillis(now.getTime() + this.opts.leaseMinutes * 60_000) } },
        { lastUpdateTime: doc.updateTime },
      );
    } catch (err) {
      const code = (err as { code?: number | string }).code;
      if (code === 9 || code === 5 || code === 'failed-precondition' || code === 'not-found') return null;
      throw err;
    }
    return {
      id: doc.id,
      text: e.text,
      appName: e.appName ?? null,
      createdAt: (e.createdAt as Timestamp).toDate().toISOString(),
      autocorrections: (e.autocorrections ?? []).filter((a: { typed?: string; corrected?: string }) => a?.typed && a?.corrected),
    };
  }

  // ---- corrections ----

  async saveCorrection(entryId: string, input: CorrectionInput, meta: SaveMeta): Promise<SaveResult> {
    const ref = this.entries.doc(entryId);
    const first = await ref.get();
    if (!first.exists) throw new EchoError(`No entry with id "${entryId}". Use an id from get_pending_entries.`);
    const problem = this.leaseProblem(entryId, first.data()!);
    if (problem) throw new EchoError(problem);
    const checked = checkCorrection(first.get('text'), input);
    if (!checked.ok) throw new InvalidOutput(formatErrors('The correction was not saved.', checked.errors));
    const c = checked.value;
    const repeatedWords = await this.repeatedMisspellings(entryId, c.issues);

    return this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      const e = snap.data();
      if (!e) throw new EchoError(`Entry ${entryId} was deleted.`);
      const p = this.leaseProblem(entryId, e);
      if (p) throw new EchoError(p);

      const created = (e.createdAt as Timestamp).toDate();
      const statsRef = this.user.collection('stats').doc(this.dayKey(created));
      const sentenceRef = this.user.collection('cards').doc(`sentence-${entryId}`);
      const spellingRefs = repeatedWords.map((w) => ({ w, ref: this.user.collection('cards').doc(`spelling-${cardSlug(w.original)}`) }));
      const [statsSnap, sentenceSnap, ...spellingSnaps] = await tx.getAll(statsRef, sentenceRef, ...spellingRefs.map((s) => s.ref));

      // A re-run replaces the old correction in the stats instead of counting the entry twice.
      const old = e.correction as { issues?: Issue[] } | undefined;
      this.writeStats(tx, statsRef, statsSnap!.data(), {
        entries: old ? 0 : 1,
        words: old ? 0 : (e.wordCount ?? countWords(e.text)),
        add: errorTags(c.issues),
        remove: old ? errorTags(old.issues ?? []) : [],
      });

      tx.update(ref, {
        status: 'corrected',
        lease: FieldValue.delete(),
        error: FieldValue.delete(),
        correction: { ...c, model: meta.model, promptVersion: meta.promptVersion, correctedAt: FieldValue.serverTimestamp() },
      });

      const cardsCreated: string[] = [];
      const now = Timestamp.fromDate(this.now());
      const srs = { due: now, stability: 0, difficulty: 0, reps: 0, lapses: 0, lastReviewedAt: null };
      if (c.issues.some((i) => i.severity === 'major') && !sentenceSnap!.exists) {
        tx.create(sentenceRef, { type: 'sentence', entryId, front: e.text, back: c.minimal, tags: c.tags, srs, createdAt: now });
        cardsCreated.push(sentenceRef.id);
      }
      spellingRefs.forEach(({ w, ref: cardRef }, i) => {
        if (spellingSnaps[i]!.exists) return;
        tx.create(cardRef, { type: 'spelling', entryId, front: w.original, back: w.fix, tags: ['spelling'], srs, createdAt: now });
        cardsCreated.push(cardRef.id);
      });
      return { entryId, status: 'corrected' as const, tags: c.tags, cardsCreated };
    });
  }

  /**
   * Spelling issues (single words) in this correction that were also misspelled in an earlier
   * corrected entry. Those become spelling cards; a one-off typo does not.
   */
  private async repeatedMisspellings(entryId: string, issues: Issue[]): Promise<Issue[]> {
    const words = issues.filter((i) => i.tag === 'spelling' && /^[\p{L}'’-]+$/u.test(i.original) && i.severity !== 'style');
    if (!words.length) return [];
    const seen = new Set<string>();
    const past = await this.entries.where('correction.tags', 'array-contains', 'spelling').orderBy('createdAt', 'desc').limit(500).select('correction.issues').get();
    for (const doc of past.docs) {
      if (doc.id === entryId) continue;
      for (const i of (doc.get('correction.issues') ?? []) as Issue[]) if (i.tag === 'spelling') seen.add(i.original.toLowerCase());
    }
    const unique = new Map<string, Issue>();
    for (const w of words) if (seen.has(w.original.toLowerCase())) unique.set(w.original.toLowerCase(), w);
    return [...unique.values()];
  }

  private writeStats(
    tx: Transaction, ref: DocumentReference, cur: DocumentData | undefined,
    d: { entries: number; words: number; add: string[]; remove: string[] },
  ) {
    const byTag: Record<string, number> = { ...(cur?.errorsByTag ?? {}) };
    for (const t of d.remove) byTag[t] = Math.max(0, (byTag[t] ?? 0) - 1);
    for (const t of d.add) byTag[t] = (byTag[t] ?? 0) + 1;
    for (const t of Object.keys(byTag)) if (byTag[t] === 0) delete byTag[t];
    const entries = (cur?.entries ?? 0) + d.entries;
    const words = (cur?.words ?? 0) + d.words;
    const errors = Object.values(byTag).reduce((a, b) => a + b, 0);
    // errorsByTag is replaced whole (not merged) so a tag that drops to 0 disappears.
    tx.set(ref, {
      entries, words, errorsByTag: byTag,
      errorsPer100Words: words > 0 ? Math.round((errors / words) * 10_000) / 100 : 0,
    }, { mergeFields: ['entries', 'words', 'errorsByTag', 'errorsPer100Words'] });
  }

  async skipEntry(entryId: string, reason: string): Promise<void> {
    const why = reason.trim();
    if (!why) throw new EchoError('Give a short reason, for example "not English" or "only a link".');
    const ref = this.entries.doc(entryId);
    await this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      const e = snap.data();
      if (!e) throw new EchoError(`No entry with id "${entryId}". Use an id from get_pending_entries.`);
      const p = this.leaseProblem(entryId, e);
      if (p) throw new EchoError(p);
      const old = e.correction as { issues?: Issue[] } | undefined;
      if (old) {
        const statsRef = this.user.collection('stats').doc(this.dayKey((e.createdAt as Timestamp).toDate()));
        const statsSnap = await tx.get(statsRef);
        this.writeStats(tx, statsRef, statsSnap.data(), { entries: -1, words: -(e.wordCount ?? countWords(e.text)), add: [], remove: errorTags(old.issues ?? []) });
      }
      tx.update(ref, { status: 'skipped', skipReason: why.slice(0, 200), lease: FieldValue.delete(), correction: FieldValue.delete() });
    });
  }

  /** The runner gave up on an entry after its retries. Only touches entries this process leased. */
  async markError(entryId: string, message: string): Promise<void> {
    const ref = this.entries.doc(entryId);
    await this.db.runTransaction(async (tx) => {
      const e = (await tx.get(ref)).data();
      if (!e || e.status !== 'processing' || e.lease?.by !== this.opts.owner) return;
      tx.update(ref, { status: 'error', lease: FieldValue.delete(), error: { message: message.slice(0, 1000), at: Timestamp.fromDate(this.now()) } });
    });
  }

  /** Hands leases this process still holds back to `pending` (the runner stopping early). */
  async releaseLeases(ids: string[]): Promise<void> {
    for (const id of ids) {
      const ref = this.entries.doc(id);
      await this.db.runTransaction(async (tx) => {
        const e = (await tx.get(ref)).data();
        if (e?.status === 'processing' && e.lease?.by === this.opts.owner) tx.update(ref, { status: 'pending', lease: FieldValue.delete() });
      });
    }
  }

  // ---- reading ----

  async searchEntries(q: { tag?: string; from?: string; to?: string; status?: string; limit: number }) {
    if (q.tag && !isTag(q.tag)) throw new EchoError(`Unknown tag "${q.tag}". Use one of: ${TAG_IDS.join(', ')}.`);
    let query: Query = this.entries;
    if (q.tag) query = query.where('correction.tags', 'array-contains', q.tag);
    else if (q.status) query = query.where('status', '==', q.status);
    if (q.from) query = query.where('createdAt', '>=', Timestamp.fromDate(parseWhen(q.from, this.opts.timeZone)));
    if (q.to) query = query.where('createdAt', '<', Timestamp.fromDate(parseWhen(q.to, this.opts.timeZone, true)));
    const filterStatus = q.tag && q.status;
    const snap = await query.orderBy('createdAt', 'desc').limit(filterStatus ? q.limit * 4 : q.limit).get();
    return snap.docs
      .filter((d) => !filterStatus || d.get('status') === q.status)
      .slice(0, q.limit)
      .map((d) => {
        const e = d.data();
        const c = e.correction;
        return {
          id: d.id, text: e.text, appName: e.appName ?? null, source: e.source,
          createdAt: (e.createdAt as Timestamp).toDate().toISOString(), status: e.status,
          ...(c ? { correction: { minimal: c.minimal, natural: c.natural, tags: c.tags, issues: c.issues, score: c.score } } : {}),
          ...(e.skipReason ? { skipReason: e.skipReason } : {}),
        };
      });
  }

  /** Error counts by tag, the mistakes I repeat most, and how errors per 100 words move week to week. */
  async errorProfile(days: number) {
    const today = this.dayKey(this.now());
    const fromKey = addDays(today, -(days - 1));
    const stats = await this.user.collection('stats').where(FieldPath.documentId(), '>=', fromKey).where(FieldPath.documentId(), '<=', today).get();

    const byTag: Record<string, number> = {};
    let entries = 0, words = 0;
    const weeks = new Map<string, { entries: number; words: number; errors: number }>();
    for (const doc of stats.docs) {
      const s = doc.data();
      entries += s.entries ?? 0;
      words += s.words ?? 0;
      let errors = 0;
      for (const [t, n] of Object.entries((s.errorsByTag ?? {}) as Record<string, number>)) { byTag[t] = (byTag[t] ?? 0) + n; errors += n; }
      const w = weekStart(doc.id);
      const cur = weeks.get(w) ?? { entries: 0, words: 0, errors: 0 };
      weeks.set(w, { entries: cur.entries + (s.entries ?? 0), words: cur.words + (s.words ?? 0), errors: cur.errors + errors });
    }
    const per100 = (e: number, w: number) => (w > 0 ? Math.round((e / w) * 10_000) / 100 : 0);
    const totalErrors = Object.values(byTag).reduce((a, b) => a + b, 0);
    const weekly = [...weeks.entries()].sort(([a], [b]) => a.localeCompare(b))
      .map(([weekStart, w]) => ({ weekStart, entries: w.entries, words: w.words, errorsPer100Words: per100(w.errors, w.words) }));

    let trend: 'improving' | 'worse' | 'steady' | 'not enough data' = 'not enough data';
    if (weekly.length >= 2) {
      const first = weekly[0]!.errorsPer100Words, last = weekly[weekly.length - 1]!.errorsPer100Words;
      trend = last < first * 0.9 ? 'improving' : last > first * 1.1 ? 'worse' : 'steady';
    }

    const corrected = await this.entries.where('status', '==', 'corrected')
      .where('createdAt', '>=', Timestamp.fromDate(startOfDay(fromKey, this.opts.timeZone)))
      .orderBy('createdAt').limit(2000).select('correction.issues').get();
    const repeats = new Map<string, { original: string; fix: string; tag: string; count: number }>();
    for (const doc of corrected.docs) {
      for (const i of (doc.get('correction.issues') ?? []) as Issue[]) {
        if (i.severity === 'style') continue;
        const key = `${i.tag}|${i.original.toLowerCase()}|${i.fix.toLowerCase()}`;
        const r = repeats.get(key) ?? { original: i.original, fix: i.fix, tag: i.tag, count: 0 };
        r.count++;
        repeats.set(key, r);
      }
    }

    return {
      days, from: fromKey, to: today, entries, words,
      errorsPer100Words: per100(totalErrors, words),
      errorsByTag: Object.fromEntries(rankTags(byTag).map((t) => [t, byTag[t]!])),
      topTags: rankTags(byTag).slice(0, 3),
      mostRepeatedMistakes: [...repeats.values()].filter((r) => r.count >= 2).sort((a, b) => b.count - a.count).slice(0, 15),
      weekly, trend,
    };
  }

  // ---- phase 6: drills and weekly reports ----

  /** `stats/{day}` documents from `fromKey` to `toKey` (inclusive). */
  private async statsBetween(fromKey: string, toKey: string) {
    const snap = await this.user.collection('stats').where(FieldPath.documentId(), '>=', fromKey).where(FieldPath.documentId(), '<=', toKey).get();
    return snap.docs.map((d) => ({ day: d.id, ...(d.data() as { entries?: number; words?: number; errorsByTag?: Record<string, number>; reviewsDone?: number }) }));
  }

  /** My top 3 error tags over the last `days` days (stats only; ties by name). */
  async topTags(days = 30): Promise<string[]> {
    const today = this.dayKey(this.now());
    const byTag: Record<string, number> = {};
    for (const s of await this.statsBetween(addDays(today, -(days - 1)), today)) {
      for (const [t, n] of Object.entries(s.errorsByTag ?? {})) byTag[t] = (byTag[t] ?? 0) + n;
    }
    return rankTags(byTag).slice(0, 3);
  }

  /**
   * Saves drills and a `drill-{id}` card for each, so they are practised with spaced repetition.
   * Only my current top 3 tags are accepted (any tag while there are no errors yet). The id comes
   * from the tag and the sentence, so a drill saved twice is kept once.
   */
  async saveDrills(input: unknown, opts: { days?: number } = {}): Promise<{ saved: string[]; existing: string[]; targetTags: string[] }> {
    const targetTags = await this.topTags(opts.days ?? 30);
    const checked = checkDrills(input, targetTags);
    if (!checked.ok) throw new InvalidOutput(formatErrors('The drills were not saved.', checked.errors));
    const items = checked.value.map((d) => ({ d, id: createHash('sha1').update(drillKey(d)).digest('hex').slice(0, 20) }));
    const refs = items.map(({ id }) => this.user.collection('drills').doc(id));
    const snaps = await this.db.getAll(...refs);
    const batch = this.db.batch();
    const now = Timestamp.fromDate(this.now());
    const saved: string[] = [], existing: string[] = [];
    items.forEach(({ d, id }, i) => {
      if (snaps[i]!.exists) { existing.push(id); return; }
      batch.create(refs[i]!, { tag: d.tag, prompt: d.prompt, answer: d.answer, explanation: d.explanation, createdAt: now });
      batch.create(this.user.collection('cards').doc(`drill-${id}`), {
        type: 'drill', front: d.prompt, back: d.answer, tags: [d.tag],
        srs: { due: now, stability: 0, difficulty: 0, reps: 0, lapses: 0, lastReviewedAt: null }, createdAt: now,
      });
      saved.push(id);
    });
    if (saved.length) await batch.commit();
    return { saved, existing, targetTags };
  }

  /** When drills were last saved (null if never). */
  async lastDrillAt(): Promise<Date | null> {
    const snap = await this.user.collection('drills').orderBy('createdAt', 'desc').limit(1).get();
    return snap.empty ? null : (snap.docs[0]!.get('createdAt') as Timestamp).toDate();
  }

  async hasReport(weekStartKey: string): Promise<boolean> {
    return (await this.user.collection('reports').doc(weekStartKey).get()).exists;
  }

  /**
   * Everything the weekly report is written from, for the week starting Monday `ws`: the numbers,
   * the 3 weeks before, the top 3 tags with examples from my own messages, and the tags that
   * dropped. The report text is written from these facts only.
   */
  async weekSummary(ws: string) {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(ws) || weekStart(ws) !== ws) throw new EchoError(`weekStart "${ws}" must be a Monday written as yyyy-mm-dd.`);
    const end = addDays(ws, 6);
    const stats = await this.statsBetween(addDays(ws, -21), end);
    const sum = (days: typeof stats) => {
      const byTag: Record<string, number> = {};
      let entries = 0, words = 0, reviews = 0;
      for (const s of days) {
        entries += s.entries ?? 0; words += s.words ?? 0; reviews += s.reviewsDone ?? 0;
        for (const [t, n] of Object.entries(s.errorsByTag ?? {})) byTag[t] = (byTag[t] ?? 0) + n;
      }
      const errors = Object.values(byTag).reduce((a, b) => a + b, 0);
      return { entries, words, errors, reviewsDone: reviews, errorsPer100Words: per100(errors, words), byTag };
    };
    const week = sum(stats.filter((s) => s.day >= ws));
    const before = [3, 2, 1].map((k) => {
      const from = addDays(ws, -7 * k);
      const w = sum(stats.filter((s) => s.day >= from && s.day <= addDays(from, 6)));
      return { weekStart: from, entries: w.entries, words: w.words, errorsPer100Words: w.errorsPer100Words, byTag: w.byTag };
    });
    const prior = { words: before.reduce((a, w) => a + w.words, 0), byTag: {} as Record<string, number> };
    for (const w of before) for (const [t, n] of Object.entries(w.byTag)) prior.byTag[t] = (prior.byTag[t] ?? 0) + n;
    const priorPer100 = per100(Object.values(prior.byTag).reduce((a, b) => a + b, 0), prior.words);

    const topTags = rankTags(week.byTag).slice(0, 3);
    // Tags that were common before and are clearly rarer now (per 100 words).
    const improved = Object.entries(prior.byTag)
      .filter(([, n]) => n >= 2 && prior.words > 0 && week.words > 0)
      .map(([tag, n]) => ({ tag, before: per100(n, prior.words), now: per100(week.byTag[tag] ?? 0, week.words) }))
      .filter((t) => t.now <= t.before * 0.6)
      .sort((a, b) => (b.before - b.now) - (a.before - a.now))
      .slice(0, 2);

    const snap = await this.entries.where('status', '==', 'corrected')
      .where('createdAt', '>=', Timestamp.fromDate(startOfDay(ws, this.opts.timeZone)))
      .where('createdAt', '<', Timestamp.fromDate(startOfDay(addDays(ws, 7), this.opts.timeZone)))
      .orderBy('createdAt').limit(300).get();
    const examples: Record<string, { message: string; better: string; original: string; fix: string; why: string; appName: string | null }[]> = {};
    for (const tag of topTags) examples[tag] = [];
    for (const doc of snap.docs) {
      const e = doc.data();
      for (const i of (e.correction?.issues ?? []) as Issue[]) {
        const list = examples[i.tag];
        if (!list || i.severity === 'style' || list.length >= 3 || list.some((x) => x.message === e.text)) continue;
        list.push({ message: e.text, better: e.correction.minimal, original: i.original, fix: i.fix, why: i.why, appName: e.appName ?? null });
      }
    }
    return {
      weekStart: ws, weekEnd: end,
      thisWeek: { entries: week.entries, words: week.words, errors: week.errors, errorsPer100Words: week.errorsPer100Words, reviewsDone: week.reviewsDone, errorsByTag: Object.fromEntries(rankTags(week.byTag).map((t) => [t, week.byTag[t]!])) },
      weeksBefore: before.map(({ byTag: _, ...w }) => w),
      errorsPer100WordsBefore: priorPer100,
      topTags, examples, improved,
    };
  }

  async saveWeeklyReport(weekStartKey: string, markdown: string, focusTags: string[]): Promise<void> {
    const errors: string[] = [];
    if (!/^\d{4}-\d{2}-\d{2}$/.test(weekStartKey) || weekStart(weekStartKey) !== weekStartKey) errors.push(`weekStart "${weekStartKey}" must be a Monday written as yyyy-mm-dd.`);
    if (!markdown.trim()) errors.push('markdown is empty.');
    if (markdown.length > 6000) errors.push('markdown is too long; keep the report under 300 words.');
    if (focusTags.length > 3) errors.push('focusTags: give at most 3 tags.');
    for (const t of focusTags) if (!isTag(t)) errors.push(`focusTags: "${t}" is not a known tag.`);
    if (errors.length) throw new InvalidOutput(formatErrors('The report was not saved.', errors));
    await this.user.collection('reports').doc(weekStartKey).set({ markdown: markdown.trim(), focusTags, createdAt: Timestamp.fromDate(this.now()) });
  }
}

function per100(errors: number, words: number): number {
  return words > 0 ? Math.round((errors / words) * 10_000) / 100 : 0;
}

/** Tags with a count above 0, most first, ties by name. */
function rankTags(byTag: Record<string, number>): string[] {
  return Object.entries(byTag).filter(([, n]) => n > 0).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).map(([t]) => t);
}

/** Tags counted as errors: every issue except style. */
function errorTags(issues: Issue[]): string[] {
  return issues.filter((i) => i.severity !== 'style').map((i) => i.tag);
}

function countWords(text: string): number {
  return text.trim().split(/\s+/).filter(Boolean).length;
}

function cardSlug(word: string): string {
  return word.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '_').slice(0, 100);
}

export type { Correction };
