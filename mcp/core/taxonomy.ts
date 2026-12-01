import { readFileSync } from 'node:fs';

export interface TagInfo {
  id: string;
  name: string;
  definition: string;
  examples: { wrong: string; right: string }[];
}

export interface Taxonomy {
  version: number;
  severities: { id: string; definition: string }[];
  tags: TagInfo[];
}

export const TAXONOMY_URL = new URL('../../shared/taxonomy.json', import.meta.url);
export const taxonomyText: string = readFileSync(TAXONOMY_URL, 'utf8');
export const taxonomy: Taxonomy = JSON.parse(taxonomyText);
export const TAG_IDS: readonly string[] = taxonomy.tags.map((t) => t.id);
export const SEVERITIES = ['major', 'minor', 'style'] as const;
export type Severity = (typeof SEVERITIES)[number];

export function isTag(s: string): boolean {
  return TAG_IDS.includes(s);
}

/** Compact text form of the taxonomy for prompts. */
export function taxonomyForPrompt(): string {
  const tags = taxonomy.tags
    .map((t) => `- ${t.id}: ${t.definition} e.g. "${t.examples[0]!.wrong}" → "${t.examples[0]!.right}"`)
    .join('\n');
  const sev = taxonomy.severities.map((s) => `- ${s.id}: ${s.definition}`).join('\n');
  return `Tags (use exactly these ids):\n${tags}\n\nSeverities:\n${sev}`;
}
