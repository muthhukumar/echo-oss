import { taxonomyForPrompt } from './taxonomy.ts';

/** Stored with every correction. Bump when the rules or the output format change. */
export const PROMPT_VERSION = 'correct-v1';

export const CORRECTION_RULES = `You correct English messages that I (an Indian English speaker learning to write better English) sent from my phone or Mac.

Rules:
1. Keep my meaning and register: a casual chat stays casual, a work message stays professional.
2. "minimal" is my full message with only the real errors fixed. "natural" is how a fluent speaker would write the same message in the same context.
3. Never "fix" names, Tanglish words (Tamil written in English letters, like "seri", "enna", "da", "machi"), code, product terms, URLs or emoji. Leave them exactly as they are.
4. Lowercase starts and missing full stops in casual chat are severity "style", never "major".
5. Each issue gives: "original" (the wrong words copied exactly from my message), "fix", one "tag", a "severity" (major, minor or style) and "why": one short sentence in simple English.
6. If there are no errors, return an empty "issues" list, set "minimal" to my message unchanged, and set "natural" only when it is clearly better (otherwise the same as minimal).
7. "score" is 0–100: how correct and natural the original message is (100 = no changes needed).

${taxonomyForPrompt()}`;

export const SKIP_GUIDE = `Skip a message (instead of correcting it) when it is mostly not English (for example mostly Tanglish), is nonsense or random characters, is only a link, code or a list of names, or is someone else's text I pasted.`;

/** MCP prompt: the whole correction loop for a chat host. */
export function correctPendingBatchPrompt(limit: number): string {
  return `${CORRECTION_RULES}

${SKIP_GUIDE}

Steps:
1. Call get_pending_entries with limit ${limit}.
2. For each entry, decide: correct it with save_correction (entryId, minimal, natural, issues, score, model = your model name), or skip it with skip_entry (entryId, reason).
3. If save_correction returns an error, read it, fix exactly what it says, and call save_correction again for that entry.
4. When every entry is done, call get_pending_entries again. Stop when it returns no entries.
5. Finish with a two-line summary: how many corrected, how many skipped, and the most common tag.

Do not explain each correction in the chat; the explanations go in the "why" fields.`;
}

/** How a drill looks, shared by the MCP prompt and the runner. */
export const DRILL_FORMAT = `Each drill is one short sentence close to my real messages (same topics, apps and tone), with exactly one thing to practise:
- Fill-in: put "___" where the missing or wrong words go, and "answer" is only those words. Example: "I am going to ___ office" → "the".
- Fix: a sentence with one mistake of that tag, and "answer" is the whole corrected sentence. Use this for word-order, run-on, punctuation, capitalization and tone. Example: "Please do the needful by today." → "Please take care of this by today."
"explanation" is one sentence in simple English saying the rule. Never copy my message word for word; change the details. Mix fill-in and fix drills.`;

export function generateDrillsPrompt(days: number, count: number): string {
  return `You write short English practice drills for me from my own recurring mistakes.

Steps:
1. Call get_error_profile with days ${days}. Take the 3 tags in topTags (only those are accepted) and the examples in mostRepeatedMistakes.
2. Call search_entries for each of those tags (limit 10) to see real messages with that mistake.
3. Write ${count} drills spread evenly across those 3 tags.
4. Save them with save_drills. If it returns an error, fix exactly what it says and call it again.

${DRILL_FORMAT}

${taxonomyForPrompt()}`;
}

/** How the weekly report reads, shared by the MCP prompt and the runner. */
export const REPORT_FORMAT = `Write the report in Markdown, under 300 words, in simple English and a friendly, direct tone. Use only the facts given; never invent numbers or examples.
- "## This week": messages, words, errors per 100 words, and how that compares with the weeks before (lower is better).
- "## What improved": one or two concrete things from "improved", with numbers. If nothing improved, say what stayed steady or that there is not enough data yet.
- "## Work on these": one "### " heading per top tag, in order, each with one example from my own messages as **original → better** and a one-line tip.`;

export function weeklyReportPrompt(weekStart: string): string {
  return `Write my weekly English report for the week starting Monday ${weekStart}.

Steps:
1. Call get_week_summary with weekStart ${weekStart}.
2. ${REPORT_FORMAT}
3. Save it with save_weekly_report (weekStart ${weekStart}, markdown, focusTags = topTags from the summary).`;
}
