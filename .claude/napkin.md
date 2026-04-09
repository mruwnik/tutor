# Napkin Runbook

## Curation Rules
- Re-prioritize on every read.
- Keep recurring, high-value notes only.
- Max 10 items per category.
- Each item includes date + "Do instead".

## Execution & Validation (Highest Priority)
1. **[2026-04-09] Test command for this repo**
   Do instead: `npx shadow-cljs compile test && node target/test/test.js` — test target is `:node-test` with ns-regexp `"tutor\\..*-test$"`.

## Shell & Command Reliability
1. **[2026-04-09] shadow-cljs compile requires correct ns structure**
   Do instead: Ensure namespace in `.cljs` file matches directory path exactly (e.g. `src/main/tutor/util/foo.cljs` → `tutor.util.foo`).

## Domain Behavior Guardrails
1. **[2026-04-09] Provider abstraction layer**
   Do instead: New providers register via `tutor.util.provider/register!`. Effects `:session/connect`, `:session/send`, `:session/disconnect` dispatch to registered providers.

## User Directives
1. **[2026-04-09] No backward compatibility concerns**
   Do instead: Change code freely across entire codebase; ask only if truly uncertain about scope.
