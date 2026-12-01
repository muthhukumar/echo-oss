# Echo MCP server and runner

Gives a local LLM (DeepSeek) the tools to fetch my captured messages from Firestore and save
structured corrections. Everything the model writes is checked first: unknown tags, spans that are
not in the message, bad scores and so on come back as an error the model can fix and retry, and
nothing is written.

```
core/     Firestore access, validation, leases, stats and cards, prompts (shared)
server/   MCP server: tools, the taxonomy resource, prompts (stdio, or Streamable HTTP on 127.0.0.1)
runner/   headless batch CLI for an OpenAI-compatible local endpoint, plus the launchd installer
test/     unit tests, and Firestore-emulator tests for leases, saving, the MCP loop and the runner
```

Node 22.18+ runs the TypeScript directly (type stripping), so there is no build step.

## 1. One-time setup

```sh
cd mcp && npm install
```

**Service-account key** (stays on this Mac, never in git): Firebase console → your project →
Project settings → Service accounts → *Generate new private key*.

```sh
mkdir -p ~/.config/echo && mv ~/Downloads/<your-project-id>-*.json ~/.config/echo/service-account.json
chmod 600 ~/.config/echo/service-account.json
```

### Environment

| Variable | Default | |
| --- | --- | --- |
| `ECHO_SERVICE_ACCOUNT` | — | Path to the key (or `GOOGLE_APPLICATION_CREDENTIALS`). |
| `ECHO_FIREBASE_PROJECT` | from the key | |
| `ECHO_UID` | the only user | Set it if more than one `users/*` document exists. |
| `ECHO_BATCH_SIZE` | 10 | Default `limit` of `get_pending_entries` and the runner's batch size. |
| `ECHO_LEASE_MINUTES` | 15 | How long a fetched entry is reserved for this run. |
| `ECHO_TIMEZONE` | this Mac's | Day boundaries for `stats/{yyyy-mm-dd}`. |
| `ECHO_MODEL_NAME` | `mcp-host` | Stored as `correction.model` when the host's model doesn't pass `model`. |
| `ECHO_MCP_PORT` | 8765 | Port for `--http`. |

Runner only:

| Variable | Default | |
| --- | --- | --- |
| `ECHO_LLM_MODEL` | — (required) | e.g. `deepseek-r1:14b` (Ollama) or the model id LM Studio shows. |
| `ECHO_LLM_BASE_URL` | `http://127.0.0.1:11434/v1` | Ollama. LM Studio is `http://127.0.0.1:1234/v1`. Must be localhost (set `ECHO_LLM_ALLOW_LAN=1` for a box on your own network). |
| `ECHO_LLM_JSON` | `schema` | `schema`, `object` or `none`. Falls back to `none` by itself if the server rejects it. |
| `ECHO_LLM_TIMEOUT_S` | 600 | Per request; reasoning models are slow. |
| `ECHO_LLM_TEMPERATURE` | 0.3 | |

## 2. Use it from opencode (set up in this repo)

`opencode.json` at the repo root registers the server as `echo` and makes
`opencode/deepseek-v4.1-flash-free` the default model, so opening opencode in this project is enough:

```sh
cd ~/workspace/apps/echo && opencode      # `opencode mcp list` should show "echo connected"
```

Then ask: *"Run the correct_pending_batch prompt from the echo MCP server"* (or "correct my pending
messages"). The key is read from `~/.config/echo/service-account.json`.

Note: this model runs on OpenCode's servers, not on this Mac, so the messages being corrected leave
the Mac. The runner (section 4) stays local-only.

## 3. Use it from another MCP host (LM Studio)

LM Studio → Program → *Install* → *Edit mcp.json*:

```json
{
  "mcpServers": {
    "echo": {
      "command": "/absolute/path/to/node",
      "args": ["/absolute/path/to/echo/mcp/server/main.ts"],
      "env": {
        "ECHO_SERVICE_ACCOUNT": "/absolute/path/to/service-account.json",
        "ECHO_MODEL_NAME": "deepseek-r1-distill-qwen-14b"
      }
    }
  }
}
```

Use the full path to `node` (`which node`): GUI apps don't load nvm. Any other MCP host takes the
same command, args and env. Hosts that only speak HTTP: run `npm run start:http` and point them at
`http://127.0.0.1:8765/mcp` (only localhost Host/Origin headers are accepted).

Then load a DeepSeek model that supports tool calls, start a chat, and run the
**correct_pending_batch** prompt (or say "correct my pending messages"). The model fetches up to 10
entries, saves or skips each one, and repeats until none are left.

If the model doesn't call tools reliably (some R1 distills don't), use the runner (section 4): it needs no
tool calling, only JSON output.

### Tools

| Tool | |
| --- | --- |
| `get_pending_entries(limit?, source?)` | Oldest pending entries; each is leased to this run for 15 minutes. |
| `save_correction(entryId, minimal, natural?, issues[], score, model?)` | Validates, saves, sets `corrected`, makes cards, updates `stats/{day}`. |
| `skip_entry(entryId, reason)` | Not English, nonsense, a link, pasted text. |
| `get_error_profile(days?)` | Counts by tag, top 3 tags, repeated mistakes, weekly trend. |
| `search_entries(tag?, status?, from?, to?, limit?)` | Past entries with corrections, newest first. |
| `save_drills(drills[])` | Drills on my current top 3 tags only (others are rejected); each also becomes a `drill-{id}` card. |
| `get_week_summary(weekStart)` | The facts for a week's report: numbers, the 3 weeks before, top 3 tags with my own examples, what improved. |
| `save_weekly_report(weekStart, markdown, focusTags[])` | `reports/{Monday}`; at most 3 focus tags. |

Resource `echo://taxonomy` is `shared/taxonomy.json`. Prompts: `correct_pending_batch`,
`generate_drills`, `weekly_report`.

## 4. Headless runner (Ollama or LM Studio, no chat open)

```sh
export ECHO_SERVICE_ACCOUNT=~/.config/echo/service-account.json
export ECHO_LLM_MODEL=deepseek-r1:14b          # ollama pull deepseek-r1:14b
npm run runner                                   # --max 200 --batch 10 --source android|mac
```

Per entry it asks the model for one JSON object, drops the `<think>` part, validates it, and on a bad
answer sends the errors back and retries (2 retries). After that the entry is marked `error`. If the
LLM is unreachable it stops and hands the remaining leases back.

**Nightly with launchd** (02:30 by default; copies the `ECHO_*` variables from this shell):

```sh
npm run runner:install -- --hour 2 --minute 30
launchctl kickstart gui/$(id -u)/com.muthukumar.echo.runner   # run now
tail -f ~/Library/Logs/echo/runner.log
```

**Weekly report and drills (phase 6).** After the corrections, the same run:

- writes last week's report (`reports/{Monday}`) if it is missing, so it appears on Monday morning
  (or after the first run that week if the Mac was off). The numbers and examples come from
  Firestore (`get_week_summary`); the model only writes the text, which must have the three headings.
  A week with nothing corrected gets a short report without the model.
- writes 9 new drills on the top 3 tags of the last 30 days when none were written in the last 7 days.

Run one part on its own: `npm run runner -- --only report --week 2026-11-23 --force`,
`npm run runner -- --only drills --force`.

Remove: `launchctl bootout gui/$(id -u)/com.muthukumar.echo.runner && rm ~/Library/LaunchAgents/com.muthukumar.echo.runner.plist`.
The Mac must be awake; Ollama or LM Studio's server must be running with the model available.

## What a correction writes

- `entries/{id}`: `status: corrected`, `correction` {`minimal`, `natural`, `tags`, `issues`, `score`,
  `model`, `promptVersion`, `correctedAt`}; the lease is removed. Skipped: `status: skipped`,
  `skipReason`. Gave up: `status: error`, `error` {`message`, `at`}.
- `cards/sentence-{entryId}` when any issue is `major`.
- `cards/spelling-{word}` when a word is misspelled in a second entry. (The phone also makes
  `spelling-{word}` cards for words autocorrect fixed in 3 or more messages, from the autocorrect log.)
- `stats/{yyyy-mm-dd}` (day the message was sent): `entries`, `words`, `errorsByTag`,
  `errorsPer100Words`. Style issues don't count as errors. A re-run replaces the entry's old numbers.

**Leases:** `get_pending_entries` claims each entry with a write that only succeeds if the entry is
unchanged since it was read, so two runs never get the same entry. Only the run holding the lease
can save or skip it; a lease that runs out (a crashed run) is picked up again.

## Tests

```sh
npm run test:unit   # no emulator
npm test            # starts the Firestore emulator (Java 21+; uses Android Studio's JDK if needed)
npm run typecheck
```
