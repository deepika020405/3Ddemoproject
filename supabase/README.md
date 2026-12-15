# Supabase + Brevo Setup (Step by Step)

You do **not** need to share your Supabase keys or buy a domain to start testing locally.

## 1. Add your Supabase keys privately in `local.properties`
Open `local.properties` in the project root (already ignored by Git) and add:

```properties
SUPABASE_URL=https://cziyytiuhlpdrtlfdlqq.supabase.co/
SUPABASE_ANON_KEY=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImN6aXl5dGl1aGxwZHJ0bGZkbHFxIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTcwNzIxOTksImV4cCI6MjExMjY0ODE5OX0.A7atRvOzJqgDlIZbTX3FZYNQf9XZOOb4gKCTs2d_uEs
SUPPORT_WEBSITE_URL=
```

*(Leave `SUPPORT_WEBSITE_URL=` blank for now. When you buy your domain later, put `SUPPORT_WEBSITE_URL=https://your-domain.com` and rebuild.)*

## 2. Create the security tables & 3-phone limit RPC
1. Open your **Supabase Dashboard → SQL Editor**.
2. Paste and run the contents of `supabase/schema.sql`.
3. In **Authentication → Providers → Email**, make sure **Enable Email provider** is turned ON.
4. In **Authentication → Email Templates** (**Confirm signup**, **Magic Link**, and **Reset Password**), include `{{ .Token }}` so users see the 6-digit code in their email for Sign Up, OTP Login, and Forgot Password.

## 3. Connect Brevo for Auth emails (OTP / Password Reset)
1. In **Brevo**, verify your sender email (**Senders, Domains & Dedicated IPs → Senders → Add a sender** — a personal Gmail/Outlook address works while testing without a domain).
2. In Brevo, go to **SMTP & API → SMTP** and copy your SMTP login & SMTP key.
3. In **Supabase Dashboard → Authentication → SMTP Settings**, enable Custom SMTP:
   - Host: `smtp-relay.brevo.com`
   - Port: `587`
   - Username / Password: your Brevo SMTP login & key
   - Sender email: the sender email you verified in Brevo

## 4. Enable "Continue with Google" (Optional)
1. In **Google Cloud Console → APIs & Services → Credentials**, create an **OAuth client ID** (Web application).
2. Under **Authorized redirect URIs**, add:
   ```text
   https://YOUR_PROJECT_ID.supabase.co/auth/v1/callback
   ```
3. In **Supabase Dashboard → Authentication → Providers → Google**, turn it ON and paste your Google Client ID & Client Secret.
4. In **Supabase Dashboard → Authentication → URL Configuration → Redirect URLs**, add:
   ```text
   com.example.a3ddemoproject://login-callback
   ```

## 5. Connect Brevo for Database Login & 4th-Phone Block Notifications
1. Generate a Brevo **API Key** (**Brevo → SMTP & API → API Keys**).
2. Deploy the Edge Function (`supabase/functions/send-login-notification/index.ts`):
   ```sh
   supabase login
   supabase link --project-ref YOUR_PROJECT_ID
   supabase secrets set BREVO_API_KEY=your_brevo_api_key SENDER_EMAIL=your_verified_sender@gmail.com SENDER_NAME="Depth Wallpapers" WEBHOOK_SECRET=pick_any_random_secret
   supabase functions deploy send-login-notification --no-verify-jwt
   ```
3. In **Supabase Dashboard → Database → Webhooks → Create a new hook**:
   - Table: `public.login_events`
   - Events: `Insert`
   - Type: `Supabase Edge Functions` → `send-login-notification`
   - HTTP Header: `x-webhook-secret` = the `WEBHOOK_SECRET` you set above
