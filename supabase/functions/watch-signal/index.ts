import { withSupabase } from "npm:@supabase/server@1.9.2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};

function reply(status: number, body: unknown) {
  return new Response(JSON.stringify(body), { status, headers: corsHeaders });
}

function randomToken(bytes = 32): string {
  const data = new Uint8Array(bytes);
  crypto.getRandomValues(data);
  return btoa(String.fromCharCode(...data))
    .replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

function randomPairCode(): string {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const data = new Uint8Array(12);
  crypto.getRandomValues(data);
  return Array.from(data, (n) => alphabet[n % alphabet.length]).join("");
}

async function digest(value: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(bytes), (b) => b.toString(16).padStart(2, "0")).join("");
}

function bearer(req: Request): string | null {
  const value = req.headers.get("authorization") ?? "";
  return value.startsWith("Bearer ") ? value.slice(7) : null;
}

Deno.serve(withSupabase({ auth: "publishable" }, async (req, ctx) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return reply(405, { error: "method_not_allowed" });

  let body: Record<string, unknown>;
  try {
    body = await req.json();
  } catch {
    return reply(400, { error: "invalid_json" });
  }

  const db = ctx.supabaseAdmin;
  const action = body.action;

  if (action === "create") {
    const code = randomPairCode();
    const ownerToken = randomToken();
    const expiresAt = new Date(Date.now() + 30 * 60 * 1000).toISOString();
    const { data, error } = await db.from("watch_sessions").insert({
      pairing_code_hash: await digest(code),
      owner_token_hash: await digest(ownerToken),
      expires_at: expiresAt,
    }).select("id").single();
    if (error || !data) return reply(500, { error: "session_create_failed" });
    return reply(200, { sessionId: data.id, pairingCode: code, ownerToken, expiresAt });
  }

  if (action === "join") {
    const code = typeof body.pairingCode === "string" ? body.pairingCode.trim().toUpperCase() : "";
    if (!/^[A-HJ-NP-Z2-9]{12}$/.test(code)) return reply(400, { error: "invalid_pairing_code" });
    const codeHash = await digest(code);
    const { data: session, error: findError } = await db.from("watch_sessions")
      .select("id,expires_at,closed_at,viewer_token_hash")
      .eq("pairing_code_hash", codeHash).gt("expires_at", new Date().toISOString())
      .is("closed_at", null).maybeSingle();
    if (findError || !session || session.viewer_token_hash) return reply(404, { error: "pairing_unavailable" });

    const viewerToken = randomToken();
    const { data: claimed, error: claimError } = await db.from("watch_sessions")
      .update({ viewer_token_hash: await digest(viewerToken) })
      .eq("id", session.id).is("viewer_token_hash", null).select("id").maybeSingle();
    if (claimError || !claimed) return reply(409, { error: "pairing_already_used" });
    return reply(200, { sessionId: session.id, viewerToken, expiresAt: session.expires_at });
  }

  const sessionId = typeof body.sessionId === "string" ? body.sessionId : "";
  const token = bearer(req);
  if (!sessionId || !token || token.length > 256) return reply(401, { error: "unauthorized" });
  const tokenHash = await digest(token);

  const { data: session, error: sessionError } = await db.from("watch_sessions")
    .select("id,owner_token_hash,viewer_token_hash,expires_at,closed_at")
    .eq("id", sessionId).gt("expires_at", new Date().toISOString())
    .is("closed_at", null).maybeSingle();
  if (sessionError || !session) return reply(404, { error: "session_unavailable" });

  const isOwner = session.owner_token_hash === tokenHash;
  const isViewer = session.viewer_token_hash === tokenHash;
  if (!isOwner && !isViewer) return reply(401, { error: "unauthorized" });

  if (action === "send") {
    const payload = body.payload;
    if (!payload || typeof payload !== "object" || Array.isArray(payload) ||
        new TextEncoder().encode(JSON.stringify(payload)).length > 32768) {
      return reply(400, { error: "invalid_payload" });
    }
    const { error } = await db.from("watch_signals").insert({
      session_id: sessionId,
      sender_role: isOwner ? "owner" : "viewer",
      payload,
    });
    if (error) return reply(500, { error: "signal_send_failed" });
    return reply(200, { ok: true });
  }

  if (action === "poll") {
    const afterId = Number.isSafeInteger(body.afterId) && Number(body.afterId) >= 0 ? Number(body.afterId) : 0;
    const { data, error } = await db.from("watch_signals").select("id,sender_role,payload,created_at")
      .eq("session_id", sessionId).gt("id", afterId).order("id", { ascending: true }).limit(100);
    if (error) return reply(500, { error: "signal_read_failed" });
    return reply(200, { signals: data ?? [], nextAfterId: data?.length ? data[data.length - 1].id : afterId });
  }

  if (action === "close") {
    if (!isOwner) return reply(403, { error: "owner_only" });
    const { error } = await db.from("watch_sessions")
      .update({ closed_at: new Date().toISOString() }).eq("id", sessionId);
    if (error) return reply(500, { error: "session_close_failed" });
    return reply(200, { ok: true });
  }

  return reply(400, { error: "unknown_action" });
}));
