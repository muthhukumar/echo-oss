import { describe, expect, it } from 'vitest';
import { checkCorrection } from '../../core/validate.ts';
import { TAG_IDS, taxonomy } from '../../core/taxonomy.ts';

const text = 'i am going to office tomorow, will revert back';
const good = {
  minimal: 'I am going to the office tomorrow, will revert back',
  natural: "I'm going to the office tomorrow and will get back to you.",
  issues: [
    { original: 'to office', fix: 'to the office', tag: 'article', severity: 'major', why: 'A specific place needs "the".' },
    { original: 'tomorow', fix: 'tomorrow', tag: 'spelling', severity: 'minor', why: 'Tomorrow has two r\'s.' },
    { original: 'i', fix: 'I', tag: 'capitalization', severity: 'style', why: 'I is always capital.' },
  ],
  score: 62,
};

describe('checkCorrection', () => {
  it('accepts a good correction and derives the tag list', () => {
    const r = checkCorrection(text, good);
    expect(r.ok).toBe(true);
    if (r.ok) {
      expect(r.value.tags).toEqual(['article', 'spelling', 'capitalization']);
      expect(r.value.score).toBe(62);
    }
  });

  it('accepts no issues when minimal is unchanged, and fills natural from minimal', () => {
    const r = checkCorrection('see you soon', { minimal: 'see you soon', issues: [], score: 100 });
    expect(r).toMatchObject({ ok: true, value: { natural: 'see you soon', tags: [] } });
  });

  it('matches spans ignoring case, spacing and curly quotes', () => {
    const r = checkCorrection("It’s  fine", { minimal: "It's fine", issues: [{ original: "it's fine", fix: "It's fine", tag: 'capitalization', severity: 'style', why: 'x' }], score: 95 });
    expect(r.ok).toBe(true);
  });

  it('reports every problem at once, in words the model can act on', () => {
    const r = checkCorrection(text, {
      minimal: '',
      issues: [
        { original: 'to the office', fix: 'x', tag: 'grammar', severity: 'huge', why: '' },
        { original: 'tomorow', fix: 'tomorow', tag: 'spelling', severity: 'minor', why: 'y'.repeat(300) },
        'nope',
      ],
      score: 140,
    });
    expect(r.ok).toBe(false);
    if (r.ok) return;
    const all = r.errors.join('\n');
    expect(all).toContain('minimal is empty');
    expect(all).toContain('score must be from 0 to 100');
    expect(all).toContain('issues[0].original "to the office" is not in the message');
    expect(all).toContain('issues[0].tag "grammar" is not a known tag. Use one of: spelling');
    expect(all).toContain('issues[0].severity "huge"');
    expect(all).toContain('issues[0].why is empty');
    expect(all).toContain('issues[1].fix is the same as original');
    expect(all).toContain('issues[1].why is 300 characters');
    expect(all).toContain('issues[2] must be an object');
  });

  it('accepts a fix that only changes the case', () => {
    const r = checkCorrection('We need to discuss about the timeline before monday', {
      minimal: 'We need to discuss the timeline before Monday',
      issues: [
        { original: 'discuss about', fix: 'discuss', tag: 'extra-word', severity: 'major', why: 'Discuss already means talk about.' },
        { original: 'monday', fix: 'Monday', tag: 'capitalization', severity: 'minor', why: 'Days start with a capital letter.' },
      ],
      score: 70,
    });
    expect(r.ok).toBe(true);
  });

  it('rejects wrong types', () => {
    const r = checkCorrection(text, { minimal: 5, issues: 'none', score: '80' });
    expect(r.ok).toBe(false);
    if (!r.ok) expect(r.errors).toEqual(['minimal must be a string, got number.', 'score must be a number from 0 to 100.', 'issues must be a list (use [] when there are no errors).']);
  });

  it('rejects a changed minimal with no issues', () => {
    const r = checkCorrection('see u soon', { minimal: 'See you soon.', issues: [], score: 90 });
    expect(r.ok).toBe(false);
    if (!r.ok) expect(r.errors[0]).toContain('issues is empty');
  });
});

describe('taxonomy', () => {
  it('has exactly the fixed tag list from the spec', () => {
    expect(TAG_IDS).toEqual([
      'spelling', 'article', 'preposition', 'verb-tense', 'subject-verb-agreement', 'plural-singular', 'word-order',
      'word-choice', 'missing-word', 'extra-word', 'punctuation', 'capitalization', 'run-on', 'indian-english', 'tone',
    ]);
    for (const t of taxonomy.tags) expect(t.examples.length).toBeGreaterThan(0);
  });
});
