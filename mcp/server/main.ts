#!/usr/bin/env node
// Echo MCP server. stdio by default; `--http [--port 8765]` serves Streamable HTTP on 127.0.0.1 only.
import { createServer } from 'node:http';
import { parseArgs } from 'node:util';
import { createMcpHandler } from '@modelcontextprotocol/server';
import { serveStdio } from '@modelcontextprotocol/server/stdio';
import { localhostHostValidation, localhostOriginValidation, toNodeHandler } from '@modelcontextprotocol/node';
import { loadConfig } from '../core/config.ts';
import { lazyStore } from '../core/open.ts';
import { createEchoServer, type ServerContext } from './server.ts';

const { values } = parseArgs({
  options: {
    http: { type: 'boolean', default: false },
    port: { type: 'string', default: process.env.ECHO_MCP_PORT ?? '8765' },
  },
});

const config = loadConfig();
const ctx: ServerContext = {
  store: lazyStore('mcp', config),
  batchSize: config.batchSize,
  timeZone: config.timeZone,
  defaultModel: process.env.ECHO_MODEL_NAME || 'mcp-host',
};

if (values.http) {
  const port = Number(values.port);
  const handler = createMcpHandler(() => createEchoServer(ctx));
  const nodeHandler = toNodeHandler(handler);
  const validateHost = localhostHostValidation();
  const validateOrigin = localhostOriginValidation();
  const http = createServer((req, res) => {
    if (!validateHost(req, res) || !validateOrigin(req, res)) return;
    void nodeHandler(req, res);
  }).listen(port, '127.0.0.1', () => console.error(`[echo-mcp] Streamable HTTP on http://127.0.0.1:${port}/mcp`));
  const stop = async () => {
    http.close();
    await handler.close();
    process.exit(0);
  };
  process.on('SIGINT', stop);
  process.on('SIGTERM', stop);
} else {
  const handle = serveStdio(() => createEchoServer(ctx));
  const stop = () => void handle.close().finally(() => process.exit(0));
  process.on('SIGINT', stop);
  process.on('SIGTERM', stop);
  console.error('[echo-mcp] ready on stdio');
}
