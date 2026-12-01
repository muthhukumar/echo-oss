import { afterEach, describe, expect, it } from 'vitest';
import { createMcpHandler } from '@modelcontextprotocol/server';
import { Client, StreamableHTTPClientTransport } from '@modelcontextprotocol/client';
import { createEchoServer } from '../../server/server.ts';
import { entry, newUid, seed, store } from './helpers.ts';

type Text = { type: 'text'; text: string };

let cleanup: (() => Promise<void>) | undefined;
afterEach(async () => { await cleanup?.(); cleanup = undefined; });

/** A real MCP client talking to the real server (in process), like a chat host would. */
async function connect(uid: string, owner = 'mcp-test') {
  const s = store(uid, owner);
  const handler = createMcpHandler(() => createEchoServer({ store: async () => s, batchSize: 10, timeZone: 'Asia/Kolkata', defaultModel: 'mcp-host' }));
  const client = new Client({ name: 'echo-test-host', version: '1.0.0' });
  await client.connect(new StreamableHTTPClientTransport(new URL('http://test.local/mcp'), { fetch: (url, init) => handler.fetch(new Request(url, init)) }));
  cleanup = async () => { await client.close(); await handler.close(); };
  const call = async (name: string, args: Record<string, unknown>) => {
    const r = await client.callTool({ name, arguments: args });
    const text = (r.content as Text[])[0]!.text;
    return { isError: r.isError === true, text, data: r.isError ? undefined : JSON.parse(text) };
  };
  return { client, call };
}

/** Stand-in for DeepSeek: a fixed, rule-following correction for each test message. */
function fakeModel(text: string) {
  const m = /^(\w+) go to office$/.exec(text);
  if (m) {
    return {
      minimal: `${m[1]} goes to the office`,
      natural: `${m[1]} goes to the office.`,
      issues: [
        { original: 'go', fix: 'goes', tag: 'subject-verb-agreement', severity: 'major', why: 'He or she takes "goes".' },
        { original: 'to office', fix: 'to the office', tag: 'article', severity: 'minor', why: 'A specific place needs "the".' },
      ],
      score: 55,
    };
  }
  return { minimal: text, issues: [], score: 100 };
}

describe('MCP server', () => {
  it('lists the tools, the taxonomy resource and the prompts', async () => {
    const { client } = await connect(newUid());
    const tools = (await client.listTools()).tools.map((t) => t.name).sort();
    expect(tools).toEqual(['get_error_profile', 'get_pending_entries', 'get_week_summary', 'save_correction', 'save_drills', 'save_weekly_report', 'search_entries', 'skip_entry']);
    const tax = await client.readResource({ uri: 'echo://taxonomy' });
    expect(JSON.parse((tax.contents[0] as { text: string }).text).tags).toHaveLength(15);
    const p = await client.getPrompt({ name: 'correct_pending_batch', arguments: { limit: '5' } });
    const text = (p.messages[0]!.content as Text).text;
    expect(text).toContain('Call get_pending_entries with limit 5');
    expect(text).toContain('indian-english');
    expect((await client.getPrompt({ name: 'weekly_report', arguments: {} })).messages).toHaveLength(1);
    expect((await client.getPrompt({ name: 'generate_drills', arguments: { count: '6' } })).messages[0]!.content).toMatchObject({ text: expect.stringContaining('Write 6 drills') });
  });

  it('corrects 10 pending entries end to end, the way a host runs correct_pending_batch', async () => {
    const uid = newUid();
    const texts = ['He go to office', 'She go to office', 'Ravi go to office', 'see you at 5', 'thanks for the update', 'Priya go to office', 'running late by ten minutes', 'He go to office', 'call me when free', 'Arun go to office'];
    const ids = await seed(uid, texts.map((text) => ({ text })));
    await seed(uid, [{ text: 'seri da naan apram varen' }]);
    const { call } = await connect(uid);

    let corrected = 0, skipped = 0;
    for (;;) {
      const { data } = await call('get_pending_entries', { limit: 10 });
      if (data.count === 0) break;
      for (const e of data.entries) {
        if (e.text.startsWith('seri')) {
          expect((await call('skip_entry', { entryId: e.id, reason: 'mostly Tanglish' })).isError).toBe(false);
          skipped++;
          continue;
        }
        const r = await call('save_correction', { entryId: e.id, ...fakeModel(e.text), model: 'deepseek-r1-test' });
        expect(r.isError, r.text).toBe(false);
        corrected++;
      }
    }
    expect({ corrected, skipped }).toEqual({ corrected: 10, skipped: 1 });
    for (const id of ids) expect((await entry(uid, id)).status).toBe('corrected');
    expect((await entry(uid, ids[0]!)).correction).toMatchObject({ model: 'deepseek-r1-test', promptVersion: 'correct-v1', tags: ['subject-verb-agreement', 'article'] });

    const profile = (await call('get_error_profile', { days: 365 })).data;
    expect(profile).toMatchObject({ entries: 10, errorsByTag: { 'subject-verb-agreement': 6, article: 6 } });
    const found = (await call('search_entries', { tag: 'article', limit: 3 })).data;
    expect(found.count).toBe(3);
  });

  it('rejects invalid output with an error the model can act on, then accepts the fix', async () => {
    const uid = newUid();
    const [id] = await seed(uid, [{ text: 'He go to office' }]);
    const { call } = await connect(uid);
    await call('get_pending_entries', {});

    const bad = await call('save_correction', {
      entryId: id, minimal: 'He goes to the office', score: 150,
      issues: [{ original: 'he goes', fix: 'He goes', tag: 'grammar', severity: 'major', why: 'x' }],
    });
    expect(bad.isError).toBe(true);
    expect(bad.text).toContain('The correction was not saved. Fix these and call it again:');
    expect(bad.text).toContain('score must be from 0 to 100, got 150');
    expect(bad.text).toContain('issues[0].original "he goes" is not in the message');
    expect(bad.text).toContain('issues[0].tag "grammar" is not a known tag. Use one of:');

    // Wrong types are caught by the schema before the tool runs.
    const wrongType = await call('save_correction', { entryId: id, minimal: 'x', issues: 'none', score: 1 });
    expect(wrongType.isError).toBe(true);
    expect(wrongType.text).toMatch(/issues/);

    expect((await entry(uid, id!)).status).toBe('processing');
    const good = await call('save_correction', { entryId: id, ...fakeModel('He go to office') });
    expect(good.isError, good.text).toBe(false);
    expect((await entry(uid, id!)).correction.model).toBe('mcp-host');
  });

  it('two hosts at once never get the same entry', async () => {
    const uid = newUid();
    await seed(uid, Array.from({ length: 12 }, (_, i) => ({ text: `message ${i} for two hosts` })));
    const a = await connect(uid, 'host-a');
    const first = cleanup!;
    const b = await connect(uid, 'host-b');
    const [ra, rb] = await Promise.all([a.call('get_pending_entries', { limit: 8 }), b.call('get_pending_entries', { limit: 8 })]);
    const ids = [...ra.data.entries, ...rb.data.entries].map((e: { id: string }) => e.id);
    expect(ids).toHaveLength(12);
    expect(new Set(ids).size).toBe(12);
    // Host B cannot save an entry host A holds.
    const r = await b.call('save_correction', { entryId: ra.data.entries[0].id, minimal: ra.data.entries[0].text, issues: [], score: 100 });
    expect(r.isError).toBe(true);
    expect(r.text).toContain('leased by another run');
    await first();
  });
});
