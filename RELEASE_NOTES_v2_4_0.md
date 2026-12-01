# GitPush v2.4.0 — "Background & Vercel"

**Tag:** `v2.4.0`
**Title:** GitPush v2.4.0 "Background & Vercel" — edit release assets, full background transfers, Codespace sign-in fix, Vercel control

## Fixes
- 🛠 **Release assets**: rename, relabel, **replace**, delete (also several at once), download, copy link — from Edit release and from Manage assets
- 🔑 **Codespace opens signed out**: guided one-time GitHub web sign-in, persistent session, expiry and wrong-account detection

## Background work
- ⇅ New **Transfers** screen and engine: downloads, uploads and watchers keep running with the screen off, with progress notifications, Cancel, Retry and history

## Vercel (new)
- ▲ Projects, create from a GitHub repo, build settings, protection, pause/resume, delete
- 📜 Deployments: logs, redeploy (with/without cache), promote, instant rollback, cancel, delete, notify when done, AI failure explanation
- 🔐 Environment variables with .env import/export · 🌐 Domains with verify + DNS check · 🪝 Deploy hooks and webhooks · ⚡ Edge Config · 👥 Team switcher

## GitHub + Vercel + Codespaces
- ⚙ One tap: Actions workflow + Vercel secrets · env sync to Actions/Codespaces secrets · token for Codespaces · deploy hook as secret · GitHub Deployments viewer
- ☁ Codespaces: starter templates, pin, duplicate, cleanup assistant, Files tab (fetch APK/files to phone), Build APK + fetch, health check, Android/Vercel/git snippets

## Good to know
- GitHub has no API to create a web session from a token, so the web sign-in is needed once (password + 2FA or GitHub Mobile). Passkey-only accounts may need a password added.
- Vercel needs an access token (vercel.com/account/tokens) and the Vercel GitHub App installed for repos you link.
- If Android force-stops the app, running transfers stop and show as "Interrupted" – tap Retry. Allow background use in Transfers to avoid this.
- Not tested on a device or in Actions yet – paste the first build log or a screenshot if anything fails.
