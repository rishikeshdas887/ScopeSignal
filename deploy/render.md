# Render deployment (free tier) for ScopeSignal backend

## Service settings

- Repository: https://github.com/rishikeshdas887/ScopeSignal
- Root directory: leave empty (Blueprint uses backend/ context)
- Runtime: Docker
- Plan: Free
- Region: Singapore (or closest to your users)
- Health check path: /api/health
- Auto-deploy: enabled on push to main

## Environment variables (set in Render dashboard)

Required (set manually, never commit):

- GEMINI_API_KEY = (your rotated Gemini key)
- APP_CORS_ORIGINS = https://<your-cloudflare-pages-url>

Recommended (defaults shown):

- AI_PROVIDER = auto
- GEMINI_MODEL = gemini-3.5-flash-lite
- GEMINI_CONNECT_TIMEOUT_MS = 10000
- GEMINI_READ_TIMEOUT_MS = 30000
- RATE_LIMIT_TRUST_FORWARDED_HEADERS = false

Do NOT set APP_PORT or PORT. Render injects PORT automatically.
The Dockerfile uses -Dserver.port=${PORT:-8081}.

## Notes

- Free web services sleep after 15 minutes of inactivity.
  The first request after sleep may take 30-60 seconds.
  Sessions are in-memory, so a restart clears them.
- Render's reverse proxy sets X-Forwarded-For. Keep
  RATE_LIMIT_TRUST_FORWARDED_HEADERS=false unless you verify Render
  overwrites (not appends to) that header.
- Never add a payment method or select a paid plan.
- If Render demands payment verification, stop and report it.
