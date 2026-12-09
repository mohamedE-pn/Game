# Sprix Browser

- `server/`  -> Railway (proxy + Gemini). Root Directory = sprix-browser/server
- `web/`     -> Vercel (PWA). Root Directory = sprix-browser/web
- `android/` -> Android WebView app. APK is built by GitHub Actions (Actions > Build Sprix APK > Run workflow)

Railway variables: GEMINI_API_KEY (required), ACCESS_KEY (strong secret), ALLOWED_ORIGIN (Vercel URL), START_URL (optional, default https://sprix-portal.com)
