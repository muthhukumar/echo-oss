import { describe, expect, it } from 'vitest';
import { checkDrills, drillKind } from '../../core/validate.ts';

const ok = { tag: 'article', prompt: 'I am going to ____ office', answer: 'the', explanation: 'A specific place takes "the".' };

describe('checkDrills', () => {
  it('accepts fill-in and fix drills and normalises the gap', () => {
    const r = checkDrills([ok, { tag: 'word-order', prompt: 'Where you are going?', answer: 'Where are you going?', explanation: 'Questions put the verb first.' }]);
    expect(r.ok).toBe(true);
    if (!r.ok) return;
    expect(r.value[0]!.prompt).toBe('I am going to ___ office');
    expect(drillKind(r.value[0]!.prompt)).toBe('gap');
    expect(drillKind(r.value[1]!.prompt)).toBe('fix');
  });

  it('only accepts my top tags when they are given', () => {
    const r = checkDrills([ok, { ...ok, tag: 'preposition', prompt: 'I reached ___ home', answer: '(nothing)' }], ['article', 'spelling']);
    expect(r).toEqual({ ok: false, errors: ['drills[1].tag "preposition" is not one of my top tags. Use only: article, spelling.'] });
  });

  it('reports every problem at once', () => {
    const r = checkDrills([
      { tag: 'grammar', prompt: '', answer: '', explanation: 'x' },
      { tag: 'article', prompt: '___ and ___', answer: 'a', explanation: 'x' },
      { tag: 'article', prompt: 'He is good', answer: 'he is good', explanation: 'x' },
      { tag: 'article', prompt: 'I saw ___ cat', answer: 'I saw a cat in the garden near the gate', explanation: 'x' },
      ok, ok,
    ]);
    expect(r.ok).toBe(false);
    if (r.ok) return;
    expect(r.errors.join('\n')).toMatch(/drills\[0\]\.prompt is empty[\s\S]*drills\[0\]\.answer is empty[\s\S]*not a known tag[\s\S]*drills\[1\]\.prompt has 2 gaps[\s\S]*drills\[2\]: a sentence to fix needs an answer[\s\S]*drills\[3\]\.answer is long[\s\S]*drills\[5\]\.prompt repeats/);
  });

  it('rejects an empty list', () => {
    expect(checkDrills([])).toEqual({ ok: false, errors: ['drills must be a non-empty list.'] });
  });
});
