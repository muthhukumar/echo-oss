#!/usr/bin/env node
// Headless run: corrects pending entries with the local LLM, then (phase 6) writes last week's
// report when it is missing and a new set of drills once a week.
//   node runner/main.ts [--max 100] [--batch 10] [--source android|mac]
//                       [--only corrections,report,drills] [--force] [--week 2026-11-23]
import { parseArgs } from 'node:util';
import { loadConfig } from '../core/config.ts';
import { lazyStore } from '../core/open.ts';
import { LlmClient, LlmUnavailable, loadLlmConfig } from './llm.ts';
import { runBatch } from './runner.ts';
import { writeDrills, writeWeeklyReport } from './extras.ts';

const JOBS = ['corrections', 'report', 'drills'] as const;

const { values } = parseArgs({
  options: {
    max: { type: 'string', default: '200' },
    batch: { type: 'string' },
    source: { type: 'string' },
    only: { type: 'string' },
    force: { type: 'boolean', default: false },
    week: { type: 'string' },
  },
});

async function main() {
  const jobs = values.only ? values.only.split(',').map((s) => s.trim()) : [...JOBS];
  for (const j of jobs) if (!(JOBS as readonly string[]).includes(j)) throw new Error(`--only takes ${JOBS.join(', ')}; got "${j}"`);
  const config = loadConfig();
  const llm = new LlmClient(loadLlmConfig());
  const store = await lazyStore('runner', config)();
  const source = values.source;
  if (source && source !== 'android' && source !== 'mac') throw new Error('--source must be android or mac');
  const started = Date.now();
  console.error(`[runner] ${new Date().toISOString()} model ${llm.config.model} at ${llm.config.baseUrl}, user ${store.opts.uid}, jobs ${jobs.join(', ')}`);

  if (jobs.includes('corrections')) {
    const s = await runBatch(store, llm, { batchSize: values.batch ? Number(values.batch) : config.batchSize, max: Number(values.max), source });
    console.error(`[runner] corrections: ${s.corrected} corrected, ${s.skipped} skipped, ${s.errors} errors`);
    if (s.aborted) { process.exitCode = 2; return; }
  }
  // Report first: it reads last week's corrections, which the step above just finished.
  for (const job of ['report', 'drills'] as const) {
    if (!jobs.includes(job)) continue;
    try {
      const r = job === 'report'
        ? await writeWeeklyReport(store, llm, { weekStart: values.week, force: values.force })
        : await writeDrills(store, llm, { force: values.force });
      console.error(`[runner] ${job}: ${r.status} (${r.detail})`);
      if (r.status === 'error') process.exitCode = 1;
    } catch (e) {
      console.error(`[runner] ${job} failed: ${(e as Error).message}`);
      process.exitCode = e instanceof LlmUnavailable ? 2 : 1;
      if (e instanceof LlmUnavailable) return;
    }
  }
  console.error(`[runner] done in ${Math.round((Date.now() - started) / 1000)} s`);
}

main().catch((e) => {
  console.error(`[runner] ${(e as Error).message}`);
  process.exitCode = 1;
});
