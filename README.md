# Ulwembu E-Health System

React/Vite frontend for the Spring Boot backend in the sibling `E-Health-System-ulwembu-ehealth-backend` checkout. API requests use the typed clients in `src/shared/api` and target the backend origin from `VITE_API_BASE_URL`.

## Run both apps with Docker Compose

From the backend checkout:

```powershell
docker compose up --build
```

Compose starts PostgreSQL, the backend API at `http://localhost:8081`, and this frontend at `http://localhost:5173`. The compose file expects these sibling directories:

```text
newEhealthsystem/
  E-Health-System-ulwembu-ehealth-backend/
  E-Health-System-ulwembu-ehealth-frontend/
```

## Run the frontend locally

Start the database and backend first (see the backend checkout's README), then:

```powershell
Copy-Item .env.example .env.local
npm install
npm run dev
```

Vite serves the app at `http://localhost:5173`; `.env.example` points its browser API calls to `http://localhost:8081`. Change `VITE_API_BASE_URL` if the backend runs on another origin. The backend's `CORS_ALLOWED_ORIGINS` must include the frontend origin when the apps are served from different origins.

## Build and lint

```powershell
npm run build
npm run lint
```