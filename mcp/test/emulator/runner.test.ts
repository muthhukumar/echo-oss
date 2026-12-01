import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { afterEach, describe, expect, it } from 'vitest';
import { LlmClient, loadLlmConfig } from '../../runner/llm.ts';
import { runBatch } from '../../runner/runner.ts';
import { lastWeekStart, writeDrills, writeWeeklyReport } from '../../runner/extras.ts';
import { db, doc, entry, newUid, seed, store } from './helpers.ts';

let server: Server | undefined;
afterEach(() => new Promise<void>((r) => (server ? server.close(() => r()) : r())));

/** A fake OpenAI-compatible endpoint that answers with `reply(messages, call)`. */
async function fakeLlm(reply: (messages: { role: string; content: string }[], call: number, body: Record<string, unknown>) => string | { status: number; body: string }) {
  let calls = 0;
  const bodies: Record<string, unknown>[] = [];
  server = createServer((req, res) => {
    let raw = '';
    req.on('data', (c) => (raw += c));
    req.on('end', () => {
      const body = JSON.parse(raw);
      bodies.push(body);
      const out = reply(body.messages, calls++, body);
      if (typeof out !== 'string') { res.writeHead(out.status).end(out.body); return; }
      res.writeHead(200, { 'content-type': 'application/json' }).end(JSON.stringify({ choices: [{ message: { role: 'assistant', content: out } }] }));
    });
  });
  await new Promise<void>((r) => server!.listen(0, '127.0.0.1', () => r()));
  const port = (server!.address() as AddressInfo).port;
  const llm = new LlmClient(loadLlmConfig({ ECHO_LLM_BASE_URL: `http://127.0.0.1:${port}/v1`, ECHO_LLM_MODEL: 'deepseek-r1:test' }));
  return { llm, bodies, calls: () => calls };
}

const message = (messages: { role: string; content: string }[]) => JSON.parse(messages[1]!.content).message as string;
const quiet = { log: () => {} };

describe('runner', () => {
  it('strips thinking, retries with the validation errors, skips Tanglish and saves the rest', async () => {
    const uid = newUid();
    const [a, b, c] = await seed(uid, [{ text: 'He go to office' }, { text: 'seri da naan varen' }, { text: 'all good here' }]);
    const { llm, bodies } = await fakeLlm((messages) => {
      const text = message(messages);
      if (text.startsWith('seri')) return '<think>Tamil words.</think>{"action":"skip","reason":"mostly Tanglish"}';
      if (text === 'all good here') return '{"action":"correct","minimal":"all good here","natural":"All good here.","issues":[],"score":96}';
      // First answer uses a made-up tag; the retry sees the error and fixes it.
      const retry = messages.length > 2;
      const tag = retry ? 'subject-verb-agreement' : 'grammar';
      if (retry) expect(messages[messages.length - 1]!.content).toContain('"grammar" is not a known tag');
      return `<think>He takes goes {not json}</think>\n\`\`\`json\n{"action":"correct","minimal":"He goes to the office","natural":"He goes to the office.","issues":[{"original":"go","fix":"goes","tag":"${tag}","severity":"major","why":"He takes goes."},{"original":"to office","fix":"to the office","tag":"article","severity":"minor","why":"Needs the."}],"score":55}\n\`\`\``;
    });
    const s = await runBatch(store(uid, 'runner-1'), llm, { batchSize: 10, max: 50, ...quiet });
    expect(s).toEqual({ corrected: 2, skipped: 1, errors: 0 });
    expect(await entry(uid, a!)).toMatchObject({ status: 'corrected', correction: { model: 'deepseek-r1:test', tags: ['subject-verb-agreement', 'article'] } });
    expect(await entry(uid, b!)).toMatchObject({ status: 'skipped', skipReason: 'mostly Tanglish' });
    expect(await entry(uid, c!)).toMatchObject({ status: 'corrected', correction: { natural: 'All good here.' } });
    expect(bodies[0]!.response_format).toMatchObject({ type: 'json_schema' });
    // The retry does not send the thinking back.
    const retryBody = bodies.find((x) => (x.messages as unknown[]).length > 2)!;
    expect(JSON.stringify(retryBody.messages)).not.toContain('He takes goes {not json}');
  });

  it('gives up after 2 retries and marks the entry as error', async () => {
    const uid = newUid();
    const [id] = await seed(uid, [{ text: 'He go to office' }]);
    const { llm, calls } = await fakeLlm(() => 'I think the sentence is fine.');
    const s = await runBatch(store(uid), llm, { batchSize: 10, max: 10, ...quiet });
    expect(s).toEqual({ corrected: 0, skipped: 0, errors: 1 });
    expect(calls()).toBe(3);
    expect(await entry(uid, id!)).toMatchObject({ status: 'error', error: { message: expect.stringContaining('No valid JSON') } });
  });

  it('falls back to plain text when the server rejects response_format', async () => {
    const uid = newUid();
    await seed(uid, [{ text: 'ok fine then' }]);
    const { llm, bodies } = await fakeLlm((_m, _n, body) => body.response_format
      ? { status: 400, body: '{"error":"response_format json_schema is not supported"}' }
      : '{"action":"correct","minimal":"ok fine then","issues":[],"score":90}');
    expect(await runBatch(store(uid), llm, { batchSize: 10, max: 10, ...quiet })).toMatchObject({ corrected: 1 });
    expect(bodies).toHaveLength(2);
  });

  it('stops and hands the leases back when the LLM is down', async () => {
    const uid = newUid();
    const ids = await seed(uid, [{ text: 'first one here' }, { text: 'second one here' }]);
    const { llm } = await fakeLlm(() => ({ status: 500, body: 'model not loaded' }));
    const s = await runBatch(store(uid), llm, { batchSize: 10, max: 10, ...quiet });
    expect(s.aborted).toContain('model not loaded');
    for (const id of ids) expect((await entry(uid, id)).status).toBe('pending');
  });

  it('only talks to a local LLM', () => {
    expect(() => loadLlmConfig({ ECHO_LLM_BASE_URL: 'https://api.deepseek.com/v1', ECHO_LLM_MODEL: 'x' })).toThrow('must point at this Mac');
    expect(() => loadLlmConfig({})).toThrow('ECHO_LLM_MODEL');
    expect(loadLlmConfig({ ECHO_LLM_MODEL: 'm' }).baseUrl).toBe('http://127.0.0.1:11434/v1');
  });
});

describe('runner extras (phase 6)', () => {
  const now = new Date('2026-11-30T03:00:00Z'); // Monday in India
  const meta = { model: 'm', promptVersion: 'correct-v1' };

  async function seedWeek(uid: string) {
    const s = store(uid, 'o', { now: () => now });
    const ids = await seed(uid, [
      { text: 'Yesterday I go home early', createdAt: new Date('2026-11-24T06:00:00Z') },
      { text: 'I am going to office now', createdAt: new Date('2026-11-25T06:00:00Z') },
    ]);
    await s.saveCorrection(ids[0]!, { minimal: 'Yesterday I went home early', issues: [{ original: 'go', fix: 'went', tag: 'verb-tense', severity: 'major', why: 'Yesterday is past.' }], score: 60 }, meta);
    await s.saveCorrection(ids[1]!, { minimal: 'I am going to the office now', issues: [{ original: 'to office', fix: 'to the office', tag: 'article', severity: 'minor', why: 'Needs "the".' }], score: 70 }, meta);
    return s;
  }

  const report = '## This week\n2 messages.\n\n## What improved\nNot enough data yet.\n\n## Work on these\n### Verb tense\n**I go → I went**';

  it('writes last week\'s report once, retrying until the headings are there', async () => {
    const uid = newUid();
    const s = await seedWeek(uid);
    const { llm, bodies } = await fakeLlm((messages) => messages.length > 2
      ? `<think>fix it</think>${JSON.stringify({ markdown: report })}`
      : JSON.stringify({ markdown: '## This week\nShort.' }));
    const r = await writeWeeklyReport(s, llm, { weekStart: lastWeekStart(s, now) });
    expect(r).toMatchObject({ status: 'saved', detail: '2026-11-23: focus article, verb-tense' });
    expect(bodies[0]!.response_format).toMatchObject({ json_schema: { name: 'echo_report' } });
    expect(JSON.parse((bodies[0]!.messages as { content: string }[])[1]!.content)).toMatchObject({ weekStart: '2026-11-23', thisWeek: { entries: 2 } });
    expect((bodies[1]!.messages as { content: string }[]).at(-1)!.content).toContain('"## Work on these"');
    expect((await doc(`users/${uid}/reports/2026-11-23`)).data()).toMatchObject({ markdown: report, focusTags: ['article', 'verb-tense'] });
    expect(await writeWeeklyReport(s, llm, { weekStart: '2026-11-23' })).toMatchObject({ status: 'not due' });
  });

  it('writes a quiet-week report without the LLM', async () => {
    const uid = newUid();
    const { llm, calls } = await fakeLlm(() => 'unused');
    const r = await writeWeeklyReport(store(uid, 'o', { now: () => now }), llm, { weekStart: '2026-11-23' });
    expect(r.status).toBe('saved');
    expect(calls()).toBe(0);
    expect((await doc(`users/${uid}/reports/2026-11-23`)).data()!.markdown).toContain('No corrected messages');
  });

  it('writes drills on my top tags once a week', async () => {
    const uid = newUid();
    const s = await seedWeek(uid);
    const { llm } = await fakeLlm((messages) => {
      const sys = messages[0]!.content;
      expect(sys).toContain('these tags only: article, verb-tense');
      // First try sneaks in an off-target tag; the retry fixes it.
      const extra = messages.length > 2 ? [] : [{ tag: 'preposition', prompt: 'I reached ___ home', answer: 'home', explanation: 'x' }];
      return JSON.stringify({ drills: [
        { tag: 'article', prompt: 'She is at ___ hospital now', answer: 'the', explanation: 'A known place takes "the".' },
        { tag: 'verb-tense', prompt: 'Last week we go to Chennai.', answer: 'Last week we went to Chennai.', explanation: 'Last week is past.' },
        ...extra,
      ] });
    });
    const r = await writeDrills(s, llm, { now });
    expect(r).toEqual({ status: 'saved', detail: '2 new drills on article, verb-tense' });
    const cards = await db.collection(`users/${uid}/cards`).where('type', '==', 'drill').get();
    expect(cards.size).toBe(2);
    expect(await writeDrills(s, llm, { now })).toMatchObject({ status: 'not due' });
    expect(await writeDrills(s, llm, { now: new Date(now.getTime() + 7 * 86_400_000) })).toMatchObject({ status: 'saved', detail: '0 new drills on article, verb-tense' });
  });

  it('has nothing to drill without errors', async () => {
    const { llm } = await fakeLlm(() => 'unused');
    expect(await writeDrills(store(newUid()), llm)).toMatchObject({ status: 'nothing to do' });
  });
});
