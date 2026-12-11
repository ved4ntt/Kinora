# Xperience source (private, server-side)

The Xperience link contains a personal signed token, so it is **not** in any app, in the website, or in Git.

| Where | What |
|---|---|
| Supabase table `app_secrets` (service role only, RLS on, no policies) | row `xperience_manifest_url` = the full manifest link |
| Supabase edge function `xperience` (this folder is its source) | forwards `manifest.json`, `catalog`, `meta`, `stream`, `subtitles` for **signed-in Kinora users only** |
| Apps (Android, Windows) | list `<project>/functions/v1/xperience/manifest.json` as a built-in, private add-on; requests carry the user's session token |
| Website | `www/kxperience.js` does the same for the web build |

Rows are not hard-coded anywhere: every catalog in the manifest becomes a Home row, however many there are, and its streams show up in the source list.

**Rotate or replace the link:** `update public.app_secrets set value = '<new manifest link>' where name = 'xperience_manifest_url';` (the function re-reads it within 5 minutes).

**Deploy changes:** Supabase dashboard > Edge Functions > xperience, or `supabase functions deploy xperience --no-verify-jwt` (verify_jwt is off on purpose: the new publishable keys are not JWTs, the function checks the user token itself).

**Check it by hand** (replace both values; the token is the `access_token` of a signed-in user):
`curl -H "apikey: <publishable key>" -H "Authorization: Bearer <access token>" https://<project>.supabase.co/functions/v1/xperience/manifest.json`
