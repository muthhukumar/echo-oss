/** Minimal client for an OpenAI-compatible chat endpoint on this Mac (Ollama, LM Studio, llama.cpp). */

export interface ChatMessage {
  role: 'system' | 'user' | 'assistant';
  content: string;
}

export interface LlmConfig {
  baseUrl: string;
  model: string;
  apiKey?: string;
  timeoutMs: number;
  /** schema: JSON-schema output; object: any JSON object; none: plain text (parsed afterwards). */
  jsonMode: 'schema' | 'object' | 'none';
  temperature: number;
}

export class LlmUnavailable extends Error {}

const LOCAL_HOSTS = new Set(['localhost', '127.0.0.1', '::1', '[::1]']);

export function loadLlmConfig(env = process.env): LlmConfig {
  const baseUrl = (env.ECHO_LLM_BASE_URL || 'http://127.0.0.1:11434/v1').replace(/\/+$/, '');
  const model = env.ECHO_LLM_MODEL;
  if (!model) throw new Error('Set ECHO_LLM_MODEL to the local model name, e.g. deepseek-r1:14b (Ollama) or the model id LM Studio shows.');
  const host = new URL(baseUrl).hostname;
  // The spec allows no cloud LLM: only this Mac, or a LAN machine when explicitly allowed.
  if (!LOCAL_HOSTS.has(host) && env.ECHO_LLM_ALLOW_LAN !== '1') {
    throw new Error(`ECHO_LLM_BASE_URL must point at this Mac (localhost), got ${host}. Set ECHO_LLM_ALLOW_LAN=1 only for a model on your own network.`);
  }
  const jsonMode = (env.ECHO_LLM_JSON || 'schema') as LlmConfig['jsonMode'];
  if (!['schema', 'object', 'none'].includes(jsonMode)) throw new Error('ECHO_LLM_JSON must be schema, object or none.');
  return {
    baseUrl, model, apiKey: env.ECHO_LLM_API_KEY || undefined, jsonMode,
    timeoutMs: Number(env.ECHO_LLM_TIMEOUT_S || 600) * 1000,
    temperature: Number(env.ECHO_LLM_TEMPERATURE || 0.3),
  };
}

export const OUTPUT_SCHEMA = {
  type: 'object',
  properties: {
    action: { type: 'string', enum: ['correct', 'skip'] },
    reason: { type: 'string' },
    minimal: { type: 'string' },
    natural: { type: 'string' },
    issues: {
      type: 'array',
      items: {
        type: 'object',
        properties: {
          original: { type: 'string' }, fix: { type: 'string' }, tag: { type: 'string' },
          severity: { type: 'string', enum: ['major', 'minor', 'style'] }, why: { type: 'string' },
        },
        required: ['original', 'fix', 'tag', 'severity', 'why'],
      },
    },
    score: { type: 'number' },
  },
  required: ['action'],
} as const;

export const DRILLS_SCHEMA = {
  type: 'object',
  properties: {
    drills: {
      type: 'array',
      items: {
        type: 'object',
        properties: { tag: { type: 'string' }, prompt: { type: 'string' }, answer: { type: 'string' }, explanation: { type: 'string' } },
        required: ['tag', 'prompt', 'answer', 'explanation'],
      },
    },
  },
  required: ['drills'],
} as const;

export const REPORT_SCHEMA = {
  type: 'object',
  properties: { markdown: { type: 'string' } },
  required: ['markdown'],
} as const;

export class LlmClient {
  private jsonMode: LlmConfig['jsonMode'];
  readonly config: LlmConfig;

  constructor(config: LlmConfig) {
    this.config = config;
    this.jsonMode = config.jsonMode;
  }

  /** `schema` is the JSON schema asked for in `schema` mode (default: a correction). */
  async chat(messages: ChatMessage[], schema: { name: string; schema: object } = { name: 'echo_correction', schema: OUTPUT_SCHEMA }): Promise<string> {
    const res = await this.post(messages, schema);
    if (res.status === 400 && this.jsonMode !== 'none') {
      const body = await res.text();
      if (/response_format|json_schema|json_object|grammar/i.test(body)) {
        // Some servers reject one of the JSON modes; fall back to plain text and parse it.
        console.error(`[runner] the server rejected response_format=${this.jsonMode}; continuing without it`);
        this.jsonMode = 'none';
        return this.chat(messages, schema);
      }
      throw new LlmUnavailable(`LLM request failed (400): ${body.slice(0, 300)}`);
    }
    if (!res.ok) throw new LlmUnavailable(`LLM request failed (${res.status}): ${(await res.text()).slice(0, 300)}`);
    const data = (await res.json()) as { choices?: { message?: { content?: string | null } }[] };
    const content = data.choices?.[0]?.message?.content;
    if (typeof content !== 'string') throw new LlmUnavailable('LLM reply had no message content.');
    return content;
  }

  private async post(messages: ChatMessage[], schema: { name: string; schema: object }): Promise<Response> {
    const body: Record<string, unknown> = { model: this.config.model, messages, temperature: this.config.temperature, stream: false };
    if (this.jsonMode === 'schema') body.response_format = { type: 'json_schema', json_schema: { name: schema.name, schema: schema.schema } };
    else if (this.jsonMode === 'object') body.response_format = { type: 'json_object' };
    try {
      return await fetch(`${this.config.baseUrl}/chat/completions`, {
        method: 'POST',
        headers: { 'content-type': 'application/json', ...(this.config.apiKey ? { authorization: `Bearer ${this.config.apiKey}` } : {}) },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(this.config.timeoutMs),
      });
    } catch (e) {
      throw new LlmUnavailable(`Could not reach the local LLM at ${this.config.baseUrl} (${(e as Error).message}). Is Ollama or LM Studio running?`);
    }
  }
}
