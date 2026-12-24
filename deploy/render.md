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
- APP_CORS_ORIGINS = https://scope-signal-gray.vercel.app

Recommended (defaults shown):

- AI_PROVIDER = auto
- GEMINI_MODEL = gemini-3.5-flash-lite
- GEMINI_CONNECT_TIMEOUT_MS = 10000
- GEMINI_READ_TIMEOUT_MS = 30000
- RATE_LIMIT_TRUST_FORWARDED_HEADERS = false

Persistence (free Render PostgreSQL; verified live 24 Dec 2026):

- DATABASE_URL = internal connection string from Render PostgreSQL `scopesignal-db`
- DATABASE_USERNAME / DATABASE_PASSWORD = leave empty if credentials are in the URL
- DATABASE_POOL_SIZE = 3
- FEEDBACK_PUBLIC_THRESHOLD = 5
- FEEDBACK_MODERATION_KEY = leave unset unless moderated aggregate comments are wanted

Do NOT set APP_PORT or PORT. Render injects PORT automatically.
The Dockerfile uses -Dserver.port=${PORT:-8081}.

## Notes

- Live URLs: https://scope-signal-gray.vercel.app (frontend),
  https://scopesignal-backend.onrender.com/api/health (backend).
- Free web services sleep after 15 minutes of inactivity.
  The first request after sleep may take 30-60 seconds. The frontend pre-warms
  /api/health and shows wake copy; GET requests retry only network/502/503/504.
- A GitHub Actions workflow (`.github/workflows/keep-alive.yml`) pings
  https://scopesignal-backend.onrender.com/api/health every 5 minutes, so
  the free backend never sleeps and cold starts are eliminated.
- Sessions persist in PostgreSQL and expire after 2 hours without updates.
- The free Render PostgreSQL database expires on 22 January 2027, 22:09 UTC and
  has no managed backup.
- Render's reverse proxy sets X-Forwarded-For. Keep
  RATE_LIMIT_TRUST_FORWARDED_HEADERS=false unless you verify Render
  overwrites (not appends to) that header.
- Never add a payment method or select a paid plan.
- If Render demands payment verification, stop and report it.
