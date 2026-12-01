import { CORRECTION_RULES, PROMPT_VERSION, SKIP_GUIDE } from '../core/prompts.ts';
import { extractJson, stripThinking } from '../core/llm-json.ts';
import { InvalidOutput, type EchoStore, type PendingEntry } from '../core/store.ts';
import { LlmUnavailable, type ChatMessage, type LlmClient } from './llm.ts';

export const MAX_RETRIES = 2;

export const OUTPUT_FORMAT = `Reply with one JSON object only, no other text.
To correct: {"action":"correct","minimal":"...","natural":"...","issues":[{"original":"...","fix":"...","tag":"...","severity":"major|minor|style","why":"..."}],"score":0-100}
To skip: {"action":"skip","reason":"a few words"}`;

export type Outcome = 'corrected' | 'skipped' | 'error';

export interface RunSummary {
  corrected: number;
  skipped: number;
  errors: number;
  /** Set when the LLM stopped answering; the remaining leases were handed back. */
  aborted?: string;
}

export function systemPrompt(): string {
  return `${CORRECTION_RULES}\n\n${SKIP_GUIDE}\n\n${OUTPUT_FORMAT}`;
}

export function entryMessage(e: PendingEntry): string {
  return JSON.stringify({ app: e.appName ?? undefined, autocorrectedWhileTyping: e.autocorrections.length ? e.autocorrections : undefined, message: e.text });
}

/** One entry: ask, validate, and on a bad answer tell the model what was wrong (up to MAX_RETRIES times). */
export async function processEntry(store: EchoStore, llm: LlmClient, entry: PendingEntry): Promise<{ outcome: Outcome; detail: string }> {
  const messages: ChatMessage[] = [{ role: 'system', content: systemPrompt() }, { role: 'user', content: entryMessage(entry) }];
  let problem = '';
  for (let attempt = 0; attempt <= MAX_RETRIES; attempt++) {
    const reply = await llm.chat(messages);
    const parsed = extractJson(reply);
    if (!parsed.ok) {
      problem = parsed.error;
    } else {
      const v = parsed.value;
      try {
        if (v.action === 'skip') {
          const reason = typeof v.reason === 'string' && v.reason.trim() ? v.reason : 'skipped by the model';
          await store.skipEntry(entry.id, reason);
          return { outcome: 'skipped', detail: reason };
        }
        const r = await store.saveCorrection(entry.id, { minimal: v.minimal, natural: v.natural, issues: v.issues, score: v.score }, { model: llm.config.model, promptVersion: PROMPT_VERSION });
        return { outcome: 'corrected', detail: r.tags.length ? r.tags.join(', ') : 'no errors' };
      } catch (e) {
        if (!(e instanceof InvalidOutput)) throw e;
        problem = e.message;
      }
    }
    messages.push(
      { role: 'assistant', content: stripThinking(reply) || reply.slice(-2000) },
      { role: 'user', content: `${problem}\n\nReply again with the whole JSON object for the same message.` },
    );
  }
  await store.markError(entry.id, problem);
  return { outcome: 'error', detail: problem.split('\n').slice(0, 3).join(' ') };
}

/** Leases batches until nothing is pending or `max` entries are done. */
export async function runBatch(
  store: EchoStore, llm: LlmClient,
  opts: { batchSize: number; max: number; source?: string; log?: (line: string) => void },
): Promise<RunSummary> {
  const log = opts.log ?? ((l: string) => console.error(l));
  const summary: RunSummary = { corrected: 0, skipped: 0, errors: 0 };
  let done = 0;
  while (done < opts.max) {
    const batch = await store.leasePending(Math.min(opts.batchSize, opts.max - done), opts.source);
    if (!batch.length) break;
    for (let i = 0; i < batch.length; i++) {
      const entry = batch[i]!;
      try {
        const { outcome, detail } = await processEntry(store, llm, entry);
        summary[outcome === 'corrected' ? 'corrected' : outcome === 'skipped' ? 'skipped' : 'errors']++;
        log(`[runner] ${entry.id} ${outcome}: ${detail}`);
      } catch (e) {
        if (e instanceof LlmUnavailable) {
          await store.releaseLeases(batch.slice(i).map((b) => b.id));
          summary.aborted = e.message;
          log(`[runner] stopped: ${e.message}`);
          return summary;
        }
        // Lease lost, entry deleted, Firestore error: leave this one, carry on with the rest.
        summary.errors++;
        log(`[runner] ${entry.id} failed: ${(e as Error).message}`);
      }
      done++;
    }
  }
  return summary;
}
