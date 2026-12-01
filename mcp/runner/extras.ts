import { DRILL_FORMAT, REPORT_FORMAT } from '../core/prompts.ts';
import { extractJson, stripThinking } from '../core/llm-json.ts';
import { addDays, dateKey, weekStart } from '../core/dates.ts';
import { InvalidOutput, type EchoStore } from '../core/store.ts';
import { taxonomy, taxonomyForPrompt } from '../core/taxonomy.ts';
import { DRILLS_SCHEMA, REPORT_SCHEMA, type ChatMessage, type LlmClient } from './llm.ts';
import { MAX_RETRIES } from './runner.ts';

/**
 * Phase 6 jobs for the nightly run: last week's report (written on Monday, or the first run after it)
 * and a fresh set of drills on my top 3 tags once a week. The numbers come from Firestore; the LLM
 * only writes the words, and its output is validated like a correction (2 retries with the errors).
 */

export type ExtraOutcome = { status: 'saved' | 'not due' | 'nothing to do' | 'error'; detail: string };

const tagName = (id: string) => taxonomy.tags.find((t) => t.id === id)?.name ?? id;

/** Ask, validate with `save`, and on InvalidOutput (or bad JSON) tell the model what to fix. */
async function askUntilValid(
  llm: LlmClient, messages: ChatMessage[], schema: { name: string; schema: object },
  save: (value: Record<string, unknown>) => Promise<string>,
): Promise<ExtraOutcome> {
  let problem = '';
  for (let attempt = 0; attempt <= MAX_RETRIES; attempt++) {
    const reply = await llm.chat(messages, schema);
    const parsed = extractJson(reply);
    if (parsed.ok) {
      try {
        return { status: 'saved', detail: await save(parsed.value) };
      } catch (e) {
        if (!(e instanceof InvalidOutput)) throw e;
        problem = e.message;
      }
    } else problem = parsed.error;
    messages.push(
      { role: 'assistant', content: stripThinking(reply) || reply.slice(-2000) },
      { role: 'user', content: `${problem}\n\nReply again with the whole JSON object.` },
    );
  }
  return { status: 'error', detail: problem.split('\n').slice(0, 3).join(' ') };
}

/** The Monday of last week, in the store's time zone. */
export function lastWeekStart(store: EchoStore, now = new Date()): string {
  return addDays(weekStart(dateKey(now, store.opts.timeZone)), -7);
}

/** A report for a week with nothing corrected: no LLM needed. */
export function quietWeekReport(ws: string): string {
  return `## This week\nNo corrected messages for the week of ${ws}. Either nothing was captured, or the correction run has not caught up yet.\n\n## What improved\nNot enough data this week.\n\n## Work on these\nKeep typing with Echo; next week's report will pick up your patterns.`;
}

export async function writeWeeklyReport(store: EchoStore, llm: LlmClient, opts: { weekStart?: string; force?: boolean } = {}): Promise<ExtraOutcome> {
  const ws = opts.weekStart ?? lastWeekStart(store);
  if (!opts.force && await store.hasReport(ws)) return { status: 'not due', detail: `report for ${ws} exists` };
  const facts = await store.weekSummary(ws);
  if (facts.thisWeek.entries === 0) {
    await store.saveWeeklyReport(ws, quietWeekReport(ws), []);
    return { status: 'saved', detail: `${ws}: quiet week` };
  }
  const system = `You write my weekly English report. I am an Indian English speaker learning to write better English; the facts below come from the messages I sent this week and their corrections.

${REPORT_FORMAT}

Reply with one JSON object only: {"markdown":"..."}`;
  const named = { ...facts, topTags: facts.topTags.map((t) => ({ tag: t, name: tagName(t) })) };
  const messages: ChatMessage[] = [{ role: 'system', content: system }, { role: 'user', content: JSON.stringify(named) }];
  return askUntilValid(llm, messages, { name: 'echo_report', schema: REPORT_SCHEMA }, async (v) => {
    const md = typeof v.markdown === 'string' ? v.markdown.trim() : '';
    const missing = ['## This week', '## What improved', '## Work on these'].filter((h) => !md.includes(h));
    const problems = [
      ...(md ? [] : ['markdown is missing or empty.']),
      ...missing.map((h) => `The report needs the heading "${h}".`),
      ...(md.split(/\s+/).length > 400 ? ['The report is too long; keep it under 300 words.'] : []),
    ];
    if (problems.length) throw new InvalidOutput(`The report was not saved. Fix these:\n${problems.map((p) => `- ${p}`).join('\n')}`);
    await store.saveWeeklyReport(ws, md, facts.topTags);
    return `${ws}: focus ${facts.topTags.join(', ') || 'none'}`;
  });
}

/** New drills when none were saved in the last `everyDays` days (or `force`). */
export async function writeDrills(store: EchoStore, llm: LlmClient, opts: { count?: number; everyDays?: number; force?: boolean; now?: Date } = {}): Promise<ExtraOutcome> {
  const now = opts.now ?? new Date();
  const last = await store.lastDrillAt();
  if (!opts.force && last && now.getTime() - last.getTime() < (opts.everyDays ?? 7) * 86_400_000 - 3_600_000) {
    return { status: 'not due', detail: `last drills ${last.toISOString().slice(0, 10)}` };
  }
  const profile = await store.errorProfile(30);
  const tags = profile.topTags;
  if (!tags.length) return { status: 'nothing to do', detail: 'no errors in the last 30 days' };
  const count = opts.count ?? 9;
  const examples = Object.fromEntries(await Promise.all(tags.map(async (t) => [t,
    (await store.searchEntries({ tag: t, status: 'corrected', limit: 6 })).map((e) => ({
      message: e.text,
      mistakes: (e.correction?.issues ?? []).filter((i: { tag: string }) => i.tag === t).map((i: { original: string; fix: string }) => `${i.original} → ${i.fix}`),
    })),
  ] as const)));
  const system = `You write short English practice drills for me from my own recurring mistakes.

Write ${count} drills spread evenly across these tags only: ${tags.join(', ')}.

${DRILL_FORMAT}

${taxonomyForPrompt()}

Reply with one JSON object only: {"drills":[{"tag":"...","prompt":"...","answer":"...","explanation":"..."}]}`;
  const user = JSON.stringify({ topTags: tags, mostRepeatedMistakes: profile.mostRepeatedMistakes.filter((m) => tags.includes(m.tag)), myMessages: examples });
  const messages: ChatMessage[] = [{ role: 'system', content: system }, { role: 'user', content: user }];
  return askUntilValid(llm, messages, { name: 'echo_drills', schema: DRILLS_SCHEMA }, async (v) => {
    const r = await store.saveDrills(v.drills);
    return `${r.saved.length} new drills on ${r.targetTags.join(', ')}`;
  });
}
