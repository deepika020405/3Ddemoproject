// Supabase Edge Function: send-login-notification
// Triggered by a Database Webhook on INSERT into public.login_events.
// Sends a transactional notification email using Brevo's API.

import { serve } from "https://deno.land/std@0.224.0/http/server.ts";

interface LoginEventRecord {
  id: string;
  user_id: string;
  email: string;
  device_id: string;
  device_name: string;
  event_type: "signup" | "login" | "blocked_device_limit";
  created_at: string;
}

serve(async (req: Request) => {
  if (req.method !== "POST") {
    return new Response("Method Not Allowed", { status: 405 });
  }

  const webhookSecret = Deno.env.get("WEBHOOK_SECRET");
  if (webhookSecret && req.headers.get("x-webhook-secret") !== webhookSecret) {
    return new Response("Unauthorized", { status: 401 });
  }

  const brevoApiKey = Deno.env.get("BREVO_API_KEY");
  const senderEmail = Deno.env.get("SENDER_EMAIL");
  const senderName = Deno.env.get("SENDER_NAME") ?? "Depth Wallpapers Security";
  const supportWebsiteUrl = Deno.env.get("SUPPORT_WEBSITE_URL") ?? "";

  if (!brevoApiKey || !senderEmail) {
    return new Response(
      JSON.stringify({ error: "Missing BREVO_API_KEY or SENDER_EMAIL secret" }),
      { status: 500, headers: { "Content-Type": "application/json" } },
    );
  }

  const payload = await req.json();
  const record: LoginEventRecord | undefined = payload?.record;
  if (!record?.email) {
    return new Response(
      JSON.stringify({ error: "Missing record.email in webhook payload" }),
      { status: 400, headers: { "Content-Type": "application/json" } },
    );
  }

  const isBlocked = record.event_type === "blocked_device_limit";
  const isSignup = record.event_type === "signup";

  const subject = isBlocked
    ? "Security Alert: 4th Phone Login Blocked"
    : isSignup
      ? "Welcome to Depth Wallpapers — Account Created"
      : "Security Notice: New Login on Your Account";

  const websiteLine = supportWebsiteUrl
    ? `<p>Need help or want to manage your 3 phones? Visit <a href="${escapeHtml(supportWebsiteUrl)}">${escapeHtml(supportWebsiteUrl)}</a>.</p>`
    : "";

  const htmlContent = isBlocked
    ? `
      <h2>Login Blocked (3-Phone Limit Reached)</h2>
      <p>Someone tried to sign in to <strong>${escapeHtml(record.email)}</strong> from a 4th phone:</p>
      <ul>
        <li><strong>Phone:</strong> ${escapeHtml(record.device_name)}</li>
        <li><strong>Time (UTC):</strong> ${escapeHtml(record.created_at)}</li>
      </ul>
      <p>Because your account is limited to 3 phones, this login was automatically blocked.</p>
      ${websiteLine}
    `
    : `
      <h2>${isSignup ? "Account Verified" : "New Login Detected"}</h2>
      <p>Your account <strong>${escapeHtml(record.email)}</strong> was accessed on:</p>
      <ul>
        <li><strong>Phone:</strong> ${escapeHtml(record.device_name)}</li>
        <li><strong>Time (UTC):</strong> ${escapeHtml(record.created_at)}</li>
      </ul>
      <p>If this wasn't you, reset your password immediately.</p>
      ${websiteLine}
    `;

  const brevoResponse = await fetch("https://api.brevo.com/v3/smtp/email", {
    method: "POST",
    headers: {
      "accept": "application/json",
      "content-type": "application/json",
      "api-key": brevoApiKey,
    },
    body: JSON.stringify({
      sender: { name: senderName, email: senderEmail },
      to: [{ email: record.email }],
      subject,
      htmlContent,
    }),
  });

  const resultText = await brevoResponse.text();
  if (!brevoResponse.ok) {
    return new Response(
      JSON.stringify({ error: "Brevo API failed", details: resultText }),
      { status: 502, headers: { "Content-Type": "application/json" } },
    );
  }

  return new Response(JSON.stringify({ sent: true }), {
    status: 200,
    headers: { "Content-Type": "application/json" },
  });
});

function escapeHtml(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}
