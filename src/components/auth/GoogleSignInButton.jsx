import { useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { Loader2 } from "lucide-react";
import { base44 } from "@/api/base44Client";
import { setSessionToken, setAccessToken } from "@/lib/customSession";
import { resumeReturnTo } from "@/lib/authReturnTo";
import { useAuth } from "@/lib/AuthContext";

const GSI_SRC = "https://accounts.google.com/gsi/client";

async function api(payload) {
  try {
    const res = await base44.functions.invoke("challengeApi", payload);
    return { status: 200, data: res.data };
  } catch (err) {
    return { status: err?.response?.status || 0, data: err?.response?.data || { error: err?.message } };
  }
}

let gsiLoading;
function loadGsi() {
  if (window.google?.accounts?.id) return Promise.resolve();
  if (!gsiLoading) {
    gsiLoading = new Promise((resolve, reject) => {
      const s = document.createElement("script");
      s.src = GSI_SRC;
      s.async = true;
      s.defer = true;
      s.onload = () => resolve();
      s.onerror = () => { gsiLoading = null; reject(new Error("Google sign-in could not load.")); };
      document.head.appendChild(s);
    });
  }
  return gsiLoading;
}

/**
 * "Sign in with Google". Renders nothing until the server reports Google
 * sign-in is configured (GOOGLE_CLIENT_ID). The server checks the Google
 * token and signs in, or for someone new asks for a date of birth first
 * (the same 16+ rule as email sign-up), then the session is stored exactly
 * as after a password login.
 */
export default function GoogleSignInButton({ divider = "or" }) {
  const { setChallengeApiSession } = useAuth();
  const holder = useRef(null);
  const [clientId, setClientId] = useState("");
  const [credential, setCredential] = useState("");
  const [needsAge, setNeedsAge] = useState(false);
  const [dob, setDob] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [underage, setUnderage] = useState(false);

  useEffect(() => {
    let alive = true;
    api({ action: "google_config" }).then(({ data }) => {
      if (alive && data?.enabled && data.client_id) setClientId(data.client_id);
    });
    return () => { alive = false; };
  }, []);

  const signIn = async (cred, dateOfBirth) => {
    setBusy(true); setError("");
    const { status, data } = await api({ action: "google_login", credential: cred, ...(dateOfBirth ? { date_of_birth: dateOfBirth } : {}) });
    setBusy(false);
    if (status === 200 && data?.success && data.user) {
      setSessionToken(data.session_token);
      setAccessToken(data.access_token);
      setChallengeApiSession(data.user);
      const dest = resumeReturnTo();
      window.location.href = dest !== "/" ? dest : "/my-dashboard";
      return;
    }
    if (data?.needs_age_confirmation) { setNeedsAge(true); if (dateOfBirth) setError(data.error || ""); return; }
    if (data?.underage) { setUnderage(true); setNeedsAge(false); setError(data.error || ""); return; }
    setError(data?.error || "Google sign-in didn't work. Please try again or use your email.");
  };

  useEffect(() => {
    if (!clientId || !holder.current) return;
    let cancelled = false;
    loadGsi().then(() => {
      if (cancelled || !holder.current) return;
      window.google.accounts.id.initialize({
        client_id: clientId,
        callback: (resp) => { if (resp?.credential) { setCredential(resp.credential); signIn(resp.credential); } },
        ux_mode: "popup",
        cancel_on_tap_outside: true,
      });
      window.google.accounts.id.renderButton(holder.current, {
        theme: "outline", size: "large", shape: "pill", text: "continue_with", logo_alignment: "left",
        width: Math.min(400, holder.current.offsetWidth || 360),
      });
    }).catch((e) => setError(e.message));
    return () => { cancelled = true; };
  }, [clientId]);

  if (!clientId) return null;

  const maxDob = new Date(Date.now() - 86400000).toISOString().slice(0, 10);
  return (
    <div className="mt-5">
      {divider && (
        <div className="mb-4 flex items-center gap-3 text-xs font-semibold uppercase tracking-wider text-muted-foreground">
          <span className="h-px flex-1 bg-border" /> {divider} <span className="h-px flex-1 bg-border" />
        </div>
      )}
      <div ref={holder} className={`flex min-h-[44px] justify-center ${needsAge || underage ? "hidden" : ""}`} />

      {needsAge && (
        <form
          className="space-y-3 rounded-2xl border border-border bg-secondary p-4"
          onSubmit={(e) => { e.preventDefault(); if (dob) signIn(credential, dob); }}
        >
          <p className="text-sm font-semibold text-foreground">One quick step: your date of birth</p>
          <p className="text-xs text-muted-foreground">You must be 16 or older to create your own account. It's kept with your account, like on the email sign-up.</p>
          <label className="block text-sm" htmlFor="google-dob">Date of birth</label>
          <input id="google-dob" type="date" required max={maxDob} value={dob} onChange={(e) => setDob(e.target.value)} className="c53-input" />
          <button type="submit" disabled={busy || !dob} className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-xl bg-primary text-sm font-bold text-primary-foreground disabled:opacity-60">
            {busy && <Loader2 className="h-4 w-4 animate-spin" />} Continue with Google
          </button>
        </form>
      )}

      {busy && !needsAge && <p className="mt-2 flex items-center justify-center gap-2 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" /> Signing you in…</p>}
      {error && <p className="mt-3 rounded-lg bg-destructive/10 p-3 text-sm text-destructive" role="alert">{error}</p>}
      {underage && (
        <p className="mt-2 text-center text-sm text-muted-foreground">
          <Link to="/guardian" className="font-semibold text-primary hover:underline">A parent or guardian can register you here</Link>
        </p>
      )}
    </div>
  );
}
