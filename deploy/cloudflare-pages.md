Cloudflare Pages settings for ScopeSignal

Root directory: frontend
Build command: npm run build
Build output directory: dist
Node version: 20 or newer

Build-time environment variable:
VITE_API_BASE_URL=https://REPLACE_WITH_RENDER_BACKEND_URL

Rules:
- Do not add GEMINI_API_KEY or any backend secret here.
- Set VITE_API_BASE_URL before each production build.
- Redeploy the frontend after the backend URL changes.
