import { describe, expect, it } from 'vitest';
import { InvalidOutput } from '../../core/store.ts';
import { doc, entry, newUid, seed, store } from './helpers.ts';

const meta = { model: 'deepseek-test', promptVersion: 'correct-v1' };
// 2026-11-20 06:00 UTC = 11:30 in India, so stats/2026-11-20.
const day = 'stats/2026-11-20';

const officeText = 'i am going to office tomorow';
const officeFix = {
  minimal: 'I am going to the office tomorrow',
  natural: "I'm heading to the office tomorrow.",
  issues: [
    { original: 'to office', fix: 'to the office', tag: 'article', severity: 'major', why: 'A specific place needs "the".' },
    { original: 'tomorow', fix: 'tomorrow', tag: 'spelling', severity: 'minor', why: 'Tomorrow has two r\'s.' },
    { original: 'i', fix: 'I', tag: 'capitalization', severity: 'style', why: 'I is always a capital.' },
  ],
  score: 60,
};

describe('saveCorrection', () => {
  it('saves the correction, makes a sentence card for a major issue and counts the stats', async () => {
    const uid = newUid();
    const [id] = await seed(uid, [{ text: officeText }]);
    const s = store(uid);
    await s.leasePending(1);
    const r = await s.saveCorrection(id!, officeFix, meta);
    expect(r).toEqual({ entryId: id, status: 'corrected', tags: ['article', 'spelling', 'capitalization'], cardsCreated: [`sentence-${id}`] });

    const e = await entry(uid, id!);
    expect(e.status).toBe('corrected');
    expect(e.correction).toMatchObject({ minimal: officeFix.minimal, natural: officeFix.natural, score: 60, model: 'deepseek-test', promptVersion: 'correct-v1' });
    expect(e.correction.issues).toHaveLength(3);
    expect(e.correction.correctedAt).toBeDefined();

    const card = (await doc(`users/${uid}/cards/sentence-${id}`)).data()!;
    expect(card).toMatchObject({ type: 'sentence', entryId: id, front: officeText, back: officeFix.minimal, tags: ['article', 'spelling', 'capitalization'] });
    expect(card.srs).toMatchObject({ stability: 0, difficulty: 0, reps: 0, lapses: 0, lastReviewedAt: null });

    // Style issues are not errors: 2 errors in 6 words.
    expect((await doc(`users/${uid}/${day}`)).data()).toEqual({ entries: 1, words: 6, errorsByTag: { article: 1, spelling: 1 }, errorsPer100Words: 33.33 });
  });

  it('makes no card for minor or style issues, and none for a correct message', async () => {
    const uid = newUid();
    const [a, b] = await seed(uid, [{ text: 'see you tomorow' }, { text: 'see you soon' }]);
    const s = store(uid);
    const r1 = await s.saveCorrection(a!, { minimal: 'see you tomorrow', issues: [{ original: 'tomorow', fix: 'tomorrow', tag: 'spelling', severity: 'minor', why: 'Two r\'s.' }], score: 85 }, meta);
    const r2 = await s.saveCorrection(b!, { minimal: 'see you soon', issues: [], score: 100 }, meta);
    expect(r1.cardsCreated).toEqual([]);
    expect(r2.cardsCreated).toEqual([]);
    expect((await doc(`users/${uid}/${day}`)).data()).toMatchObject({ entries: 2, words: 6, errorsByTag: { spelling: 1 }, errorsPer100Words: 16.67 });
  });

  it('makes a spelling card the second time the same word is misspelled', async () => {
    const uid = newUid();
    const [a, b] = await seed(uid, [{ text: 'I will recieve it' }, { text: 'did you recieve my mail' }]);
    const s = store(uid);
    const spell = (orig: string) => ({ original: orig, fix: 'receive', tag: 'spelling', severity: 'minor', why: 'I before E except after C.' });
    expect((await s.saveCorrection(a!, { minimal: 'I will receive it', issues: [spell('recieve')], score: 80 }, meta)).cardsCreated).toEqual([]);
    expect((await s.saveCorrection(b!, { minimal: 'did you receive my mail', issues: [spell('recieve')], score: 80 }, meta)).cardsCreated).toEqual(['spelling-recieve']);
    expect((await doc(`users/${uid}/cards/spelling-recieve`)).data()).toMatchObject({ type: 'spelling', front: 'recieve', back: 'receive', tags: ['spelling'] });
  });

  it('a re-run replaces the old correction in the stats instead of counting twice', async () => {
    const uid = newUid();
    const [id] = await seed(uid, [{ text: officeText }]);
    const s = store(uid);
    await s.saveCorrection(id!, officeFix, meta);
    // The app's "re-run correction" puts it back to pending.
    await (await import('./helpers.ts')).db.doc(`users/${uid}/entries/${id}`).update({ status: 'pending' });
    await s.saveCorrection(id!, { ...officeFix, issues: [officeFix.issues[0]!] }, meta);
    expect((await doc(`users/${uid}/${day}`)).data()).toEqual({ entries: 1, words: 6, errorsByTag: { article: 1 }, errorsPer100Words: 16.67 });
  });

  it('rejects invalid output with a useful error and writes nothing', async () => {
    const uid = newUid();
    const [id] = await seed(uid, [{ text: officeText }]);
    const s = store(uid);
    const bad = { ...officeFix, issues: [{ original: 'to the office', fix: 'x', tag: 'grammar', severity: 'major', why: 'y' }] };
    const err = await s.saveCorrection(id!, bad, meta).catch((e) => e);
    expect(err).toBeInstanceOf(InvalidOutput);
    expect(err.message).toMatch(/^The correction was not saved\. Fix these and call it again:/);
    expect(err.message).toContain('"to the office" is not in the message');
    expect(err.message).toContain('"grammar" is not a known tag');
    expect((await entry(uid, id!)).status).toBe('pending');
    expect((await doc(`users/${uid}/${day}`)).exists).toBe(false);
  });

  it('refuses unknown, corrected and skipped entries', async () => {
    const uid = newUid();
    const [a, b] = await seed(uid, [{ text: 'hello there friend' }, { text: 'hello again friend' }]);
    const s = store(uid);
    const ok = (t: string) => ({ minimal: t, issues: [], score: 100 });
    await expect(s.saveCorrection('nope', ok('x'), meta)).rejects.toThrow('No entry with id "nope"');
    await s.saveCorrection(a!, ok('hello there friend'), meta);
    await expect(s.saveCorrection(a!, ok('hello there friend'), meta)).rejects.toThrow('already corrected');
    await s.skipEntry(b!, 'not English');
    await expect(s.saveCorrection(b!, ok('hello again friend'), meta)).rejects.toThrow('was skipped');
  });
});

describe('skip, error, search and profile', () => {
  it('skips with a reason and marks runner failures', async () => {
    const uid = newUid();
    const [a, b] = await seed(uid, [{ text: 'seri da naan varen' }, { text: 'broken output entry' }]);
    const s = store(uid);
    await expect(s.skipEntry(a!, '  ')).rejects.toThrow('short reason');
    await s.skipEntry(a!, 'mostly Tanglish');
    expect(await entry(uid, a!)).toMatchObject({ status: 'skipped', skipReason: 'mostly Tanglish' });
    await s.leasePending(1);
    await s.markError(b!, 'no JSON after 3 tries');
    expect(await entry(uid, b!)).toMatchObject({ status: 'error', error: { message: 'no JSON after 3 tries' } });
  });

  it('searches by tag, status and date, and builds the error profile', async () => {
    const uid = newUid();
    const now = new Date('2026-11-27T10:00:00Z');
    const days = (n: number) => new Date(now.getTime() - n * 86_400_000);
    const ids = await seed(uid, [
      { text: 'He go to office', createdAt: days(14) },
      { text: 'She go to office', createdAt: days(8) },
      { text: 'They is late today', createdAt: days(1) },
      { text: 'all good here today', createdAt: days(0) },
    ]);
    const s = store(uid, 'o', { now: () => now });
    const go = (who: string) => ({
      minimal: `${who} goes to the office`,
      issues: [
        { original: 'go', fix: 'goes', tag: 'subject-verb-agreement', severity: 'major', why: 'He/she takes "goes".' },
        { original: 'to office', fix: 'to the office', tag: 'article', severity: 'minor', why: 'Needs "the".' },
      ],
      score: 50,
    });
    await s.saveCorrection(ids[0]!, go('He'), meta);
    await s.saveCorrection(ids[1]!, go('She'), meta);
    await s.saveCorrection(ids[2]!, { minimal: 'They are late today', issues: [{ original: 'is', fix: 'are', tag: 'subject-verb-agreement', severity: 'major', why: 'They takes "are".' }], score: 70 }, meta);

    const svaHits = await s.searchEntries({ tag: 'subject-verb-agreement', limit: 10 });
    expect(svaHits.map((h) => h.id)).toEqual([ids[2], ids[1], ids[0]]);
    expect(svaHits[0]!.correction!.minimal).toBe('They are late today');
    expect((await s.searchEntries({ status: 'pending', limit: 10 })).map((h) => h.id)).toEqual([ids[3]]);
    expect((await s.searchEntries({ from: '2026-11-26', limit: 10 })).map((h) => h.id)).toEqual([ids[3], ids[2]]);
    expect((await s.searchEntries({ to: '2026-11-19', limit: 10 })).map((h) => h.id)).toEqual([ids[1], ids[0]]);
    await expect(s.searchEntries({ tag: 'grammar', limit: 1 })).rejects.toThrow('Unknown tag');

    const p = await s.errorProfile(30);
    expect(p).toMatchObject({ entries: 3, words: 12, errorsByTag: { 'subject-verb-agreement': 3, article: 2 }, topTags: ['subject-verb-agreement', 'article'] });
    expect(p.errorsPer100Words).toBe(41.67);
    expect(p.mostRepeatedMistakes).toEqual([
      { original: 'go', fix: 'goes', tag: 'subject-verb-agreement', count: 2 },
      { original: 'to office', fix: 'to the office', tag: 'article', count: 2 },
    ]);
    expect(p.weekly.map((w) => w.weekStart)).toEqual(['2026-11-09', '2026-11-16', '2026-11-23']);
    expect(p.trend).toBe('improving');
    expect((await s.errorProfile(7)).entries).toBe(1);
  });

  it('saves drills as practice cards, only on my top tags, once', async () => {
    const uid = newUid();
    const now = new Date('2026-11-27T10:00:00Z');
    const s = store(uid, 'o', { now: () => now });
    // No errors yet: any known tag is fine.
    await expect(s.saveDrills([{ tag: 'grammar', prompt: '', answer: 'a', explanation: 'e' }])).rejects.toThrow(/prompt is empty[\s\S]*not a known tag/);
    const [id] = await seed(uid, [{ text: 'He go to office', createdAt: now }]);
    await s.saveCorrection(id!, {
      minimal: 'He goes to the office',
      issues: [
        { original: 'go', fix: 'goes', tag: 'subject-verb-agreement', severity: 'major', why: 'He takes "goes".' },
        { original: 'to office', fix: 'to the office', tag: 'article', severity: 'minor', why: 'Needs "the".' },
      ],
      score: 50,
    }, meta);
    expect(await s.topTags()).toEqual(['article', 'subject-verb-agreement']);
    await expect(s.saveDrills([{ tag: 'preposition', prompt: 'I reached ___ home', answer: 'home', explanation: 'e' }])).rejects.toThrow('Use only: article, subject-verb-agreement');

    const drills = [
      { tag: 'article', prompt: 'I am going to ___ office', answer: 'the', explanation: 'A specific place.' },
      { tag: 'subject-verb-agreement', prompt: 'She go to the gym daily.', answer: 'She goes to the gym daily.', explanation: 'She takes "goes".' },
    ];
    const r = await s.saveDrills(drills);
    expect(r.saved).toHaveLength(2);
    expect(r.targetTags).toEqual(['article', 'subject-verb-agreement']);
    expect((await doc(`users/${uid}/drills/${r.saved[0]}`)).data()).toMatchObject({ tag: 'article', prompt: 'I am going to ___ office', answer: 'the' });
    expect((await doc(`users/${uid}/cards/drill-${r.saved[0]}`)).data()).toMatchObject({ type: 'drill', front: 'I am going to ___ office', back: 'the', tags: ['article'], srs: { reps: 0 } });
    // The same drills again: nothing new.
    const again = await s.saveDrills(drills);
    expect(again).toMatchObject({ saved: [], existing: r.saved });
    expect(await s.lastDrillAt()).toEqual(now);
  });

  it('builds the week summary from stats and my own messages', async () => {
    const uid = newUid();
    const now = new Date('2026-11-30T03:00:00Z'); // Monday morning in India
    const s = store(uid, 'o', { now: () => now });
    // Two weeks before: article mistakes; last week (from 2026-11-23): only a tense mistake.
    const ids = await seed(uid, [
      { text: 'I went to office early', createdAt: new Date('2026-11-10T06:00:00Z') },
      { text: 'He reached office late', createdAt: new Date('2026-11-11T06:00:00Z') },
      { text: 'Yesterday I go home early', createdAt: new Date('2026-11-24T06:00:00Z') },
      { text: 'Tomorrow we will meet here', createdAt: new Date('2026-11-25T06:00:00Z') },
    ]);
    const art = (m: string) => ({ minimal: m, issues: [{ original: 'office', fix: 'the office', tag: 'article', severity: 'minor', why: 'Needs "the".' }], score: 70 });
    await s.saveCorrection(ids[0]!, art('I went to the office early'), meta);
    await s.saveCorrection(ids[1]!, art('He reached the office late'), meta);
    await s.saveCorrection(ids[2]!, { minimal: 'Yesterday I went home early', issues: [{ original: 'go', fix: 'went', tag: 'verb-tense', severity: 'major', why: 'Yesterday is past.' }], score: 60 }, meta);
    await s.saveCorrection(ids[3]!, { minimal: 'Tomorrow we will meet here', issues: [], score: 98 }, meta);

    await expect(s.weekSummary('2026-11-24')).rejects.toThrow('must be a Monday');
    const w = await s.weekSummary('2026-11-23');
    expect(w.thisWeek).toMatchObject({ entries: 2, words: 10, errors: 1, errorsPer100Words: 10, errorsByTag: { 'verb-tense': 1 } });
    expect(w.weeksBefore.map((x) => [x.weekStart, x.entries])).toEqual([['2026-11-02', 0], ['2026-11-09', 2], ['2026-11-16', 0]]);
    expect(w.errorsPer100WordsBefore).toBe(22.22);
    expect(w.topTags).toEqual(['verb-tense']);
    expect(w.examples['verb-tense']).toEqual([{ message: 'Yesterday I go home early', better: 'Yesterday I went home early', original: 'go', fix: 'went', why: 'Yesterday is past.', appName: 'WhatsApp' }]);
    expect(w.improved).toEqual([{ tag: 'article', before: 22.22, now: 0 }]);
  });

  it('validates and saves weekly reports', async () => {
    const uid = newUid();
    const s = store(uid);
    await expect(s.saveWeeklyReport('2026-11-25', '# hi', ['article'])).rejects.toThrow('must be a Monday');
    await expect(s.saveWeeklyReport('2026-11-23', 'x', ['article', 'spelling', 'tone', 'run-on'])).rejects.toThrow('at most 3');
    await s.saveWeeklyReport('2026-11-23', '## This week\nGood.', ['article']);
    expect(await s.hasReport('2026-11-23')).toBe(true);
    expect((await doc(`users/${uid}/reports/2026-11-23`)).data()).toMatchObject({ markdown: '## This week\nGood.', focusTags: ['article'] });
  });
});
