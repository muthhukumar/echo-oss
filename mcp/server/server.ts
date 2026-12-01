import { McpServer } from '@modelcontextprotocol/server';
import * as z from 'zod';
import { EchoError, type EchoStore } from '../core/store.ts';
import { TAG_IDS, taxonomyText } from '../core/taxonomy.ts';
import { PROMPT_VERSION, correctPendingBatchPrompt, generateDrillsPrompt, weeklyReportPrompt } from '../core/prompts.ts';
import { addDays, dateKey, weekStart } from '../core/dates.ts';

export interface ServerContext {
  /** Opened lazily so the server starts (and lists tools) even before Firestore is reachable. */
  store: () => Promise<EchoStore>;
  batchSize: number;
  timeZone: string;
  /** Stored as `correction.model` when the host does not say which model it runs. */
  defaultModel: string;
}

type ToolResult = { content: { type: 'text'; text: string }[]; isError?: boolean };

const json = (value: unknown): ToolResult => ({ content: [{ type: 'text', text: JSON.stringify(value, null, 2) }] });
const fail = (message: string): ToolResult => ({ content: [{ type: 'text', text: message }], isError: true });

/** Model-fixable problems come back as error results; anything else is logged and summarised. */
async function run(fn: () => Promise<ToolResult>): Promise<ToolResult> {
  try {
    return await fn();
  } catch (e) {
    if (e instanceof EchoError) return fail(e.message);
    console.error('[echo-mcp]', e);
    return fail(`Server error: ${(e as Error).message}`);
  }
}

const tagList = TAG_IDS.join(', ');

export function createEchoServer(ctx: ServerContext): McpServer {
  const server = new McpServer(
    { name: 'echo', version: '0.4.0' },
    {
      instructions:
        'Echo stores English messages I sent. Correct them with get_pending_entries → save_correction / skip_entry. ' +
        'Run the correct_pending_batch prompt for the full instructions, and read the taxonomy resource for the error tags.',
    },
  );

  server.registerTool(
    'get_pending_entries',
    {
      title: 'Get pending entries',
      description:
        `Returns up to "limit" messages waiting for correction (id, text, appName, createdAt, autocorrections) and leases them to you ` +
        `for a few minutes so no other run takes them. Correct each with save_correction or skip it with skip_entry. An empty list means nothing is waiting.`,
      inputSchema: z.object({
        limit: z.number().int().min(1).max(50).optional().describe(`How many entries (default ${ctx.batchSize}).`),
        source: z.enum(['android', 'mac']).optional().describe('Only entries from this device type.'),
      }),
    },
    async ({ limit, source }) => run(async () => {
      const entries = await (await ctx.store()).leasePending(limit ?? ctx.batchSize, source);
      return json({ count: entries.length, entries });
    }),
  );

  server.registerTool(
    'save_correction',
    {
      title: 'Save a correction',
      description:
        'Saves the correction for one entry from get_pending_entries. "minimal" fixes only real errors; "natural" is how a fluent speaker would say it. ' +
        `Each issue: original (exact words from the message), fix, tag (${tagList}), severity (major, minor, style), why (one short sentence). ` +
        'Use issues: [] when the message is correct. If the result is an error, fix what it says and call again.',
      inputSchema: z.object({
        entryId: z.string().min(1),
        minimal: z.string().describe('The full message with only real errors fixed.'),
        natural: z.string().optional().describe('How a fluent speaker would write it; same as minimal if not clearly better.'),
        issues: z.array(z.object({
          original: z.string(),
          fix: z.string(),
          tag: z.string().describe(`One of: ${tagList}`),
          severity: z.string().describe('major, minor or style'),
          why: z.string().describe('One short sentence in simple English.'),
        })),
        score: z.number().describe('0–100: how correct and natural the original is.'),
        model: z.string().optional().describe('Your model name, e.g. deepseek-r1-distill-qwen-14b.'),
      }),
      annotations: { idempotentHint: true },
    },
    async ({ entryId, model, ...input }) => run(async () => {
      const result = await (await ctx.store()).saveCorrection(entryId, input, { model: model?.trim() || ctx.defaultModel, promptVersion: PROMPT_VERSION });
      return json({ saved: true, ...result });
    }),
  );

  server.registerTool(
    'skip_entry',
    {
      title: 'Skip an entry',
      description: 'Marks an entry as not to be corrected: not English (e.g. mostly Tanglish), nonsense, only a link or code, or pasted text.',
      inputSchema: z.object({ entryId: z.string().min(1), reason: z.string().describe('A few words, e.g. "mostly Tanglish".') }),
      annotations: { idempotentHint: true },
    },
    async ({ entryId, reason }) => run(async () => {
      await (await ctx.store()).skipEntry(entryId, reason);
      return json({ skipped: true, entryId });
    }),
  );

  server.registerTool(
    'get_error_profile',
    {
      title: 'Error profile',
      description: 'Error counts by tag, the top 3 tags, the mistakes repeated most, and the weekly trend of errors per 100 words.',
      inputSchema: z.object({ days: z.number().int().min(1).max(365).optional().describe('Look back this many days (default 30).') }),
      annotations: { readOnlyHint: true },
    },
    async ({ days }) => run(async () => json(await (await ctx.store()).errorProfile(days ?? 30))),
  );

  server.registerTool(
    'search_entries',
    {
      title: 'Search entries',
      description: 'Past entries with their corrections, newest first. Filter by error tag, status and date range (yyyy-mm-dd).',
      inputSchema: z.object({
        tag: z.string().optional().describe(`One of: ${tagList}`),
        status: z.enum(['pending', 'processing', 'corrected', 'skipped', 'error']).optional(),
        from: z.string().optional().describe('First day, yyyy-mm-dd.'),
        to: z.string().optional().describe('Last day (inclusive), yyyy-mm-dd.'),
        limit: z.number().int().min(1).max(100).optional().describe('Default 20.'),
      }),
      annotations: { readOnlyHint: true },
    },
    async ({ limit, ...q }) => run(async () => {
      const entries = await (await ctx.store()).searchEntries({ ...q, limit: limit ?? 20 });
      return json({ count: entries.length, entries });
    }),
  );

  server.registerTool(
    'save_drills',
    {
      title: 'Save practice drills',
      description:
        'Saves practice drills built from my recurring mistakes; each becomes a practice card. Only my current top 3 error tags ' +
        '(get_error_profile topTags) are accepted. Each drill: tag, prompt, answer, explanation. A fill-in drill has one "___" in the prompt ' +
        'and the answer is the missing words; a fix drill is a sentence with one error and the answer is the corrected sentence.',
      inputSchema: z.object({
        drills: z.array(z.object({ tag: z.string(), prompt: z.string(), answer: z.string(), explanation: z.string() })).min(1).max(50),
      }),
      annotations: { idempotentHint: true },
    },
    async ({ drills }) => run(async () => {
      const r = await (await ctx.store()).saveDrills(drills);
      return json({ saved: r.saved.length, alreadySaved: r.existing.length, targetTags: r.targetTags });
    }),
  );

  server.registerTool(
    'get_week_summary',
    {
      title: 'Week summary',
      description:
        'The facts for one week\'s report: messages, words, errors per 100 words, the 3 weeks before, the top 3 tags with examples ' +
        'from my own messages, and tags that improved. Use it before save_weekly_report.',
      inputSchema: z.object({ weekStart: z.string().describe('Monday, yyyy-mm-dd.') }),
      annotations: { readOnlyHint: true },
    },
    async ({ weekStart: ws }) => run(async () => json(await (await ctx.store()).weekSummary(ws.trim()))),
  );

  server.registerTool(
    'save_weekly_report',
    {
      title: 'Save weekly report',
      description: 'Saves the weekly report (Markdown) for the week starting on a Monday, with the 3 focus tags.',
      inputSchema: z.object({
        weekStart: z.string().describe('Monday, yyyy-mm-dd.'),
        markdown: z.string(),
        focusTags: z.array(z.string()).max(3),
      }),
      annotations: { idempotentHint: true },
    },
    async ({ weekStart: ws, markdown, focusTags }) => run(async () => {
      await (await ctx.store()).saveWeeklyReport(ws, markdown, focusTags);
      return json({ saved: true, weekStart: ws });
    }),
  );

  server.registerResource(
    'taxonomy',
    'echo://taxonomy',
    { title: 'Error tags', description: 'The fixed error-tag list with definitions and examples, and the severities.', mimeType: 'application/json' },
    async (uri) => ({ contents: [{ uri: uri.href, mimeType: 'application/json', text: taxonomyText }] }),
  );

  server.registerPrompt(
    'correct_pending_batch',
    {
      title: 'Correct pending messages',
      description: 'Fetches waiting messages and corrects or skips each one until none are left.',
      argsSchema: z.object({ limit: z.string().optional().describe(`Entries per batch (default ${ctx.batchSize}).`) }),
    },
    ({ limit }) => userPrompt(correctPendingBatchPrompt(clampInt(limit, ctx.batchSize, 1, 50))),
  );

  server.registerPrompt(
    'generate_drills',
    {
      title: 'Generate practice drills',
      description: 'Writes drills that target my top 3 error tags and saves them.',
      argsSchema: z.object({
        days: z.string().optional().describe('Look back this many days (default 30).'),
        count: z.string().optional().describe('How many drills (default 9).'),
      }),
    },
    ({ days, count }) => userPrompt(generateDrillsPrompt(clampInt(days, 30, 1, 365), clampInt(count, 9, 1, 50))),
  );

  server.registerPrompt(
    'weekly_report',
    {
      title: 'Weekly report',
      description: 'Writes and saves the report for last week (or the week you give).',
      argsSchema: z.object({ weekStart: z.string().optional().describe('Monday, yyyy-mm-dd (default: last week).') }),
    },
    ({ weekStart: ws }) => {
      const lastWeek = addDays(weekStart(dateKey(new Date(), ctx.timeZone)), -7);
      return userPrompt(weeklyReportPrompt(ws?.trim() || lastWeek));
    },
  );

  return server;
}

function userPrompt(text: string) {
  return { messages: [{ role: 'user' as const, content: { type: 'text' as const, text } }] };
}

/** Prompt arguments arrive as strings. */
function clampInt(raw: string | undefined, fallback: number, min: number, max: number): number {
  const n = Number.parseInt(raw ?? '', 10);
  return Number.isFinite(n) ? Math.min(max, Math.max(min, n)) : fallback;
}
