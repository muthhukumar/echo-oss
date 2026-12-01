#!/usr/bin/env node
// Writes ~/Library/LaunchAgents/com.muthukumar.echo.runner.plist so the runner runs every night,
// taking the ECHO_* settings from the current shell. Then loads it with launchctl.
//   ECHO_SERVICE_ACCOUNT=... ECHO_LLM_MODEL=... node runner/install-launchd.ts [--hour 2] [--minute 30] [--print]
import { mkdirSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';

const LABEL = 'com.muthukumar.echo.runner';
const { values } = parseArgs({ options: { hour: { type: 'string', default: '2' }, minute: { type: 'string', default: '30' }, print: { type: 'boolean', default: false } } });

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const env = Object.fromEntries(Object.entries(process.env).filter(([k]) => k.startsWith('ECHO_') || k === 'GOOGLE_APPLICATION_CREDENTIALS')) as Record<string, string>;
if (!env.ECHO_LLM_MODEL) throw new Error('Set ECHO_LLM_MODEL (and ECHO_SERVICE_ACCOUNT) in this shell first; they are copied into the job.');
if (!env.ECHO_SERVICE_ACCOUNT && !env.GOOGLE_APPLICATION_CREDENTIALS) throw new Error('Set ECHO_SERVICE_ACCOUNT to the service-account key path first.');
env.PATH = process.env.PATH ?? '/usr/bin:/bin';

const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
const logDir = join(homedir(), 'Library', 'Logs', 'echo');
const plist = `<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>${LABEL}</string>
  <key>ProgramArguments</key>
  <array>
    <string>${esc(process.execPath)}</string>
    <string>${esc(join(root, 'runner', 'main.ts'))}</string>
  </array>
  <key>WorkingDirectory</key><string>${esc(root)}</string>
  <key>EnvironmentVariables</key>
  <dict>
${Object.entries(env).map(([k, v]) => `    <key>${esc(k)}</key><string>${esc(v)}</string>`).join('\n')}
  </dict>
  <key>StartCalendarInterval</key>
  <dict><key>Hour</key><integer>${Number(values.hour)}</integer><key>Minute</key><integer>${Number(values.minute)}</integer></dict>
  <key>StandardOutPath</key><string>${esc(join(logDir, 'runner.log'))}</string>
  <key>StandardErrorPath</key><string>${esc(join(logDir, 'runner.log'))}</string>
  <key>ProcessType</key><string>Background</string>
</dict>
</plist>
`;

if (values.print) {
  process.stdout.write(plist);
} else {
  const path = join(homedir(), 'Library', 'LaunchAgents', `${LABEL}.plist`);
  mkdirSync(dirname(path), { recursive: true });
  mkdirSync(logDir, { recursive: true });
  writeFileSync(path, plist, { mode: 0o600 });
  const domain = `gui/${process.getuid!()}`;
  try { execFileSync('launchctl', ['bootout', `${domain}/${LABEL}`], { stdio: 'ignore' }); } catch { /* not loaded yet */ }
  execFileSync('launchctl', ['bootstrap', domain, path], { stdio: 'inherit' });
  console.log(`Installed ${path}; runs daily at ${values.hour}:${values.minute.padStart(2, '0')}. Log: ${join(logDir, 'runner.log')}`);
  console.log(`Run it now: launchctl kickstart ${domain}/${LABEL}`);
}
