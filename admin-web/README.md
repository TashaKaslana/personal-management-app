# Admin Web Portal

Admin portal for the personal management app. The Next.js server routes call the Spring Boot API and keep the access token in an HTTP-only cookie. The browser never receives the JWT.

## Run locally

1. Start the Spring Boot backend from `backend/` (the current default port is `8080`).
2. Copy `.env.example` to `.env.local` and set `BACKEND_API_URL` if the backend runs elsewhere.
3. Install dependencies and start the portal:

   ```powershell
   npm install
   npm run dev
   ```

4. Open `http://localhost:3000` and sign in with an account whose role is `SUPER_ADMIN`, `ADMIN`, or `MODERATION`.

The portal uses the backend for notes, users, feedback, overview statistics, maintenance, and RBAC. The role checks and user safety rules are enforced by the backend as well as the portal UI.

## Build

```powershell
npm run build
```
