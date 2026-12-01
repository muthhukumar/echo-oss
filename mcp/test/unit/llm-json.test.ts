import { describe, expect, it } from 'vitest';
import { extractJson, stripThinking } from '../../core/llm-json.ts';
import { addDays, dateKey, parseWhen, startOfDay, weekStart } from '../../core/dates.ts';

describe('extractJson', () => {
  it('drops DeepSeek thinking and parses the answer', () => {
    const r = extractJson('<think>The user wrote {"a":1}… let me think</think>\n{"action":"skip","reason":"Tanglish"}');
    expect(r).toEqual({ ok: true, value: { action: 'skip', reason: 'Tanglish' } });
  });

  it('handles thinking with no opening tag', () => {
    expect(stripThinking('hmm {"x":1}\n</think>\n\n{"y":2}')).toBe('{"y":2}');
  });

  it('treats an unclosed think block as no answer', () => {
    expect(extractJson('<think>still thinking about {"a":1}')).toMatchObject({ ok: false });
  });

  it('prefers the last fenced block', () => {
    const r = extractJson('Here:\n```json\n{"v":1}\n```\nFixed:\n```json\n{"v":2}\n```');
    expect(r).toEqual({ ok: true, value: { v: 2 } });
  });

  it('finds the last top-level object in prose, with braces inside strings', () => {
    const r = extractJson('Sure! {"minimal":"use {braces}","issues":[{"a":"}"}]} hope that helps');
    expect(r).toEqual({ ok: true, value: { minimal: 'use {braces}', issues: [{ a: '}' }] } });
  });

  it('explains when there is no JSON', () => {
    const r = extractJson('I cannot help with that.');
    expect(r.ok).toBe(false);
    if (!r.ok) expect(r.error).toContain('No valid JSON object');
  });
});

describe('dates', () => {
  it('keys days in the configured time zone', () => {
    // 20:00 UTC on the 26th is 01:30 on the 27th in India.
    expect(dateKey(new Date('2026-11-26T20:00:00Z'), 'Asia/Kolkata')).toBe('2026-11-27');
    expect(startOfDay('2026-11-27', 'Asia/Kolkata').toISOString()).toBe('2026-11-26T18:30:00.000Z');
    expect(startOfDay('2026-03-09', 'America/New_York').toISOString()).toBe('2026-03-09T04:00:00.000Z');
  });

  it('finds Monday and parses inclusive ranges', () => {
    expect(weekStart('2026-11-27')).toBe('2026-11-23');
    expect(weekStart('2026-11-23')).toBe('2026-11-23');
    expect(weekStart('2026-11-29')).toBe('2026-11-23');
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
    expect(parseWhen('2026-11-27', 'UTC', true).toISOString()).toBe('2026-11-28T00:00:00.000Z');
    expect(() => parseWhen('yesterday', 'UTC')).toThrow('not a date');
  });
});
