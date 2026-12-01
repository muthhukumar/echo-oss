import { SEVERITIES, TAG_IDS, isTag, type Severity } from './taxonomy.ts';

/** What the model sends for one entry, before checking. Kept loose so every problem gets a clear message. */
export interface CorrectionInput {
  minimal: unknown;
  natural?: unknown;
  issues: unknown;
  score: unknown;
}

export interface Issue {
  original: string;
  fix: string;
  tag: string;
  severity: Severity;
  why: string;
}

export interface Correction {
  minimal: string;
  natural: string;
  tags: string[];
  issues: Issue[];
  score: number;
}

export type Checked<T> = { ok: true; value: T } | { ok: false; errors: string[] };

export const MAX_ISSUES = 30;
export const MAX_WHY = 200;

const squash = (s: string) => s.replace(/\s+/g, ' ').trim();
const quotes = (s: string) => s.replace(/[’‘]/g, "'").replace(/[“”]/g, '"');
const loose = (s: string) => quotes(squash(s)).toLowerCase();

/**
 * Checks a correction against the entry text and the tag list. Every problem is reported at once,
 * in words a model can act on, so a retry can fix them all.
 */
export function checkCorrection(text: string, input: CorrectionInput): Checked<Correction> {
  const errors: string[] = [];
  const str = (v: unknown, path: string, { required = true } = {}): string => {
    if (v === undefined || v === null) {
      if (required) errors.push(`${path} is missing.`);
      return '';
    }
    if (typeof v !== 'string') {
      errors.push(`${path} must be a string, got ${typeof v}.`);
      return '';
    }
    return v;
  };

  const minimal = str(input.minimal, 'minimal').trim();
  if (input.minimal !== undefined && typeof input.minimal === 'string' && minimal === '') errors.push('minimal is empty. Return the full message with only real errors fixed.');
  if (minimal.length > text.length * 3 + 80) errors.push('minimal is much longer than the original. It must be the same message with only the errors fixed.');
  let natural = str(input.natural, 'natural', { required: false }).trim();
  if (natural.length > text.length * 4 + 120) errors.push('natural is much longer than the original. Keep the same meaning and length.');

  const score = input.score;
  if (typeof score !== 'number' || !Number.isFinite(score)) errors.push('score must be a number from 0 to 100.');
  else if (score < 0 || score > 100) errors.push(`score must be from 0 to 100, got ${score}.`);

  const issues: Issue[] = [];
  if (!Array.isArray(input.issues)) {
    errors.push('issues must be a list (use [] when there are no errors).');
  } else {
    if (input.issues.length > MAX_ISSUES) errors.push(`At most ${MAX_ISSUES} issues; list only real errors.`);
    const lText = loose(text);
    input.issues.slice(0, MAX_ISSUES).forEach((raw, i) => {
      const p = `issues[${i}]`;
      if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
        errors.push(`${p} must be an object with original, fix, tag, severity and why.`);
        return;
      }
      const o = raw as Record<string, unknown>;
      const original = str(o.original, `${p}.original`).trim();
      const fix = str(o.fix, `${p}.fix`).trim();
      const tag = str(o.tag, `${p}.tag`).trim().toLowerCase();
      const severity = str(o.severity, `${p}.severity`).trim().toLowerCase();
      const why = str(o.why, `${p}.why`).trim();
      if (typeof o.original === 'string' && original === '') errors.push(`${p}.original is empty. Quote the words from the message that are wrong.`);
      else if (original && !lText.includes(loose(original))) errors.push(`${p}.original "${original}" is not in the message. Copy the wrong words exactly as written.`);
      // Case counts here: "monday" → "Monday" is a real capitalization fix.
      if (original && fix && quotes(squash(original)) === quotes(squash(fix))) errors.push(`${p}.fix is the same as original. Drop the issue or give the corrected words.`);
      if (tag && !isTag(tag)) errors.push(`${p}.tag "${tag}" is not a known tag. Use one of: ${TAG_IDS.join(', ')}.`);
      if (severity && !(SEVERITIES as readonly string[]).includes(severity)) errors.push(`${p}.severity "${severity}" must be one of: ${SEVERITIES.join(', ')}.`);
      if (typeof o.why === 'string' && why === '') errors.push(`${p}.why is empty. Explain the rule in one short sentence.`);
      if (why.length > MAX_WHY) errors.push(`${p}.why is ${why.length} characters; keep it to one sentence under ${MAX_WHY}.`);
      issues.push({ original, fix, tag, severity: severity as Severity, why });
    });
  }

  if (Array.isArray(input.issues) && input.issues.length === 0 && minimal && squash(minimal) !== squash(text)) {
    errors.push('minimal changes the message but issues is empty. List each change as an issue, or return the original text as minimal.');
  }

  if (errors.length) return { ok: false, errors };
  if (!natural) natural = minimal;
  const tags = [...new Set(issues.map((i) => i.tag))];
  return { ok: true, value: { minimal, natural, tags, issues, score: Math.round(score as number) } };
}

export function formatErrors(what: string, errors: string[]): string {
  return `${what} Fix these and call it again:\n${errors.map((e) => `- ${e}`).join('\n')}`;
}

// ---- drills ----

export interface Drill {
  tag: string;
  /** A sentence with one `___` gap (fill-in drill) or with one error to fix (fix drill). */
  prompt: string;
  /** The words that fill the gap, or the corrected sentence. */
  answer: string;
  explanation: string;
}

export const GAP = '___';
const GAP_RE = /_{3,}/g;

/** Fill-in drills have one gap; fix drills have none and their answer is the corrected sentence. */
export function drillKind(prompt: string): 'gap' | 'fix' {
  return prompt.includes(GAP) ? 'gap' : 'fix';
}

/**
 * Checks drills from the model. `targetTags` (my top error tags) limits which tags are allowed, so
 * drills always practise what I get wrong most; empty means any known tag.
 */
export function checkDrills(input: unknown, targetTags: readonly string[] = []): Checked<Drill[]> {
  const errors: string[] = [];
  if (!Array.isArray(input) || input.length === 0) return { ok: false, errors: ['drills must be a non-empty list.'] };
  const out: Drill[] = [];
  const seen = new Set<string>();
  input.forEach((raw, i) => {
    const p = `drills[${i}]`;
    if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
      errors.push(`${p} must be an object with tag, prompt, answer and explanation.`);
      return;
    }
    const o = raw as Record<string, unknown>;
    const get = (k: string) => (typeof o[k] === 'string' ? squash(o[k] as string) : '');
    const tag = get('tag').toLowerCase();
    const prompt = get('prompt').replace(GAP_RE, GAP);
    const answer = get('answer');
    const explanation = get('explanation');
    for (const [k, v] of [['prompt', prompt], ['answer', answer], ['explanation', explanation]] as const) if (!v) errors.push(`${p}.${k} is empty.`);
    if (!isTag(tag)) errors.push(`${p}.tag "${tag}" is not a known tag. Use one of: ${TAG_IDS.join(', ')}.`);
    else if (targetTags.length && !targetTags.includes(tag)) errors.push(`${p}.tag "${tag}" is not one of my top tags. Use only: ${targetTags.join(', ')}.`);
    if (prompt.length > 300) errors.push(`${p}.prompt is too long; keep it to one short sentence.`);
    if (explanation.length > MAX_WHY) errors.push(`${p}.explanation is ${explanation.length} characters; keep it to one sentence under ${MAX_WHY}.`);
    const gaps = prompt.split(GAP).length - 1;
    if (gaps > 1) errors.push(`${p}.prompt has ${gaps} gaps; use exactly one "${GAP}" (or none for a sentence to fix).`);
    if (gaps === 1) {
      if (answer.includes('_')) errors.push(`${p}.answer must be the words that fill the gap, not the sentence.`);
      else if (answer.split(' ').length > 6) errors.push(`${p}.answer is long for a gap; give only the missing words (up to 6).`);
    }
    if (gaps === 0 && prompt && answer && loose(prompt) === loose(answer)) {
      errors.push(`${p}: a sentence to fix needs an answer that differs from the prompt (or put "${GAP}" where the gap is).`);
    }
    const key = loose(prompt);
    if (prompt && seen.has(key)) errors.push(`${p}.prompt repeats an earlier drill; write a different sentence.`);
    seen.add(key);
    out.push({ tag, prompt, answer, explanation });
  });
  return errors.length ? { ok: false, errors } : { ok: true, value: out };
}

/** The same drill always gets the same id, so a re-run never duplicates it. */
export function drillKey(d: Drill): string {
  return `${d.tag}|${loose(d.prompt)}`;
}
