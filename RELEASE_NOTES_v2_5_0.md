# GitPush v2.5.0 — "Vercel Pro"

**Tag:** `v2.5.0`
**Title:** GitPush v2.5.0 "Vercel Pro" — deploy ZIP/folder without Git, multi-account, runtime logs, DNS, routing & crons, Telegram bot wizard

## Deploy
- ⬆ **Deploy from phone**: ZIP or folder → preflight → upload (SHA-1, parallel) → deployment → wait, in the background with Cancel
- 🔐 Per-environment variables saved before deploy; `.env` files imported, never uploaded; leak checks for public prefixes

## Accounts & projects
- 👤 Multiple Vercel accounts with switch/test/rename/remove (old token migrated)
- 📊 Project overview with health score · paginated project list with Failed/Paused/No Git filters
- 🔗 Git & runtime settings (connect repo, fork protection, LFS, region, Node.js)

## Logs & debugging
- 💻 Runtime logs · 📜 build logs with filter, search, copy, redacted share, failure diagnosis, AI explain
- ℹ Deployment inspector · ⇅ compare two deployments · 🩺 API diagnostics · 🔌 API inspector

## Domains, routing, security
- 🌐 Domain diagnostics + DNS records manager (Vercel DNS)
- 🔀 Redirects, rewrites, headers, cron jobs via `vercel.json` committed to the linked repo
- 🛡 Attack challenge mode + firewall rules view · 🔔 Activity feed and "notify on next deployment"

## Environment variables
- 🔄 Redeploy reminder after changes · ⇅ compare environments · 🔎 safety check · 🗑 delete several

## Telegram
- 🤖 Bot manager and one-tap deployment wizard (secure env vars, webhook secret, Node.js template, webhook registration, troubleshooting)

## Good to know
- Vercel's API cannot edit redirects/rewrites/crons, create DNS for external domains, or read sensitive env values – GitPush uses vercel.json commits, explains limits and offers dashboard shortcuts.
- Vercel endpoints (firewall, events, runtime logs, git link) were written from API docs and are unverified against a live account – paste any error and it will be fixed.
- Telegram bots run in webhook mode; Vercel Functions are request-driven (no polling, no always-on process).
- Compiled with javac against android.jar + stubs; 55 pure-Java tests pass. NOT built with Gradle, NOT run on a device.
