/**
 * Reasoning models (DeepSeek R1 and its distills) print their thinking before the answer, sometimes
 * without the opening <think> tag, and may wrap the JSON in a code fence. This removes the thinking
 * and returns the last JSON object in what is left.
 */
export function stripThinking(reply: string): string {
  let s = reply.replace(/<think>[\s\S]*?<\/think>/gi, '');
  const close = s.toLowerCase().lastIndexOf('</think>');
  if (close >= 0) s = s.slice(close + '</think>'.length);
  // An unclosed <think> means the answer never came.
  const open = s.toLowerCase().indexOf('<think>');
  if (open >= 0) s = s.slice(0, open);
  return s.trim();
}

export function extractJson(reply: string): { ok: true; value: Record<string, unknown> } | { ok: false; error: string } {
  const text = stripThinking(reply);
  if (!text) return { ok: false, error: 'The reply was empty after the thinking. Reply with only the JSON object.' };

  const fences = [...text.matchAll(/```(?:json)?\s*([\s\S]*?)```/gi)].map((m) => m[1]!.trim());
  for (const candidate of [...fences].reverse()) {
    const v = tryObject(candidate);
    if (v) return { ok: true, value: v };
  }

  let last: Record<string, unknown> | undefined;
  for (let i = 0; i < text.length; i++) {
    if (text[i] !== '{') continue;
    const end = matchingBrace(text, i);
    if (end < 0) continue;
    const v = tryObject(text.slice(i, end + 1));
    if (v) {
      last = v;
      i = end; // only top-level objects
    }
  }
  return last ? { ok: true, value: last } : { ok: false, error: 'No valid JSON object found in the reply. Reply with only the JSON object, no other text.' };
}

function tryObject(s: string): Record<string, unknown> | undefined {
  try {
    const v = JSON.parse(s);
    return v && typeof v === 'object' && !Array.isArray(v) ? v : undefined;
  } catch {
    return undefined;
  }
}

/** Index of the `}` that closes the `{` at `start`, skipping braces inside strings; -1 if none. */
function matchingBrace(s: string, start: number): number {
  let depth = 0, inString = false, escaped = false;
  for (let i = start; i < s.length; i++) {
    const c = s[i];
    if (inString) {
      if (escaped) escaped = false;
      else if (c === '\\') escaped = true;
      else if (c === '"') inString = false;
    } else if (c === '"') inString = true;
    else if (c === '{') depth++;
    else if (c === '}' && --depth === 0) return i;
  }
  return -1;
}
