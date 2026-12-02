# GitPush v2.6.0 — "Control Centers"

**Tag:** `v2.6.0`
**Title:** GitPush v2.6.0 "Control Centers" — 35 Vercel project tools and 35 Telegram bot tools

## Vercel project control center (project menu → Control center)
- Deploy: instant rollback · promote preview · deploy branch/commit from a list · cancel all builds · background cleanup of old deployments
- Environment: .env text editor with diff · copy to another project · compare keys · 12 service presets · bulk Sensitive
- Domains: domain + www with redirect · redirect editor · aliases · open/copy URLs
- Monitor: deployment stats + chart · branch overview · uptime check · background uptime monitor · runtime error scan
- Settings: rename · framework · functions · project switches · ignored build step · production branch · protection center
- Tools: endpoint tester · run cron now · backup / restore / clone · status card · dashboard shortcuts

## Telegram bot control center (bot → Bot control center)
- Profile, command menu per scope/language, menu button, BotFather shortcuts
- Messages: rich text + buttons, media, polls, edit/delete/pin, paced broadcast with report
- Chats: find chat ids, audience, inspector, leave
- Deploy: 8 templates, no-code commands/keywords/welcome/moderation/schedule, GitHub and Vercel notifiers (webhooks created for you), Mini App, token and secret rotation, settings export/import/clone
- Health: doctor, fix webhook, watchdog, self test, activity stats, error logs, webhook options, discard queue

## Good to know
- Written from API knowledge, NOT run against a live account. Unverified endpoints: production branch PATCH, function resourceConfig (timeout/fluid), password protection, automation bypass secret, domain redirect PATCH, runtime-log stream, Vercel webhook secret in the create response.
- Sensitive env values can never be read back, so copy/clone/backup only handle readable values (backups store key names, never values).
- Bots stay in webhook mode. One template per Vercel project; the scheduled-message add-on works with any template.
- Vercel Authentication on production blocks Telegram, GitHub and Vercel webhooks (401): turn it off in Protection center.
- Compiled with javac against android.jar + stubs; 66 pure-Java tests pass; generated bot JavaScript passes `node --check` and a mocked-Telegram smoke test. NOT built with Gradle, NOT run on a device.
