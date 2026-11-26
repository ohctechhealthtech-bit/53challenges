import React, { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Mail, Lock, Loader2, ArrowRight, LogIn } from "lucide-react";
import AuthLayout from "@/components/AuthLayout";
import GoogleSignInButton from "@/components/auth/GoogleSignInButton";
import { safeReturnTo, rememberReturnTo, resumeReturnTo } from "@/lib/authReturnTo";
import { challengeApi } from "@/lib/challengeApi";
import { setSessionToken, setAccessToken } from "@/lib/customSession";
import { useAuth } from "@/lib/AuthContext";

export default function Login() {
  const navigate = useNavigate();
  const { setChallengeApiSession } = useAuth();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  // Post-login destination (same-origin paths only). Preserved from the
  // boilerplate so deep links can resume after login.
  const returnTo = safeReturnTo();
  // Keep the destination through a verify-email detour.
  useEffect(() => { rememberReturnTo(); }, []);


  const finishLogin = (res) => {
    if (res?.requiresVerification || res?.requires_verification) {
      navigate("/verify-email", { state: { email } });
      return;
    }
    if (res?.success && res?.user) {
      setSessionToken(res.session_token);
      // Read by the SDK on the next page load and sent as a bearer header, which
      // is the only credential the entity API can see.
      setAccessToken(res.access_token);
      setChallengeApiSession(res.user);
      // Hard redirect so the AuthProvider re-initializes and picks up the
      // new Challenge-API session from storage. Default to the user's
      // dashboard; fall back to an explicit deep link when one was requested.
      const dest = resumeReturnTo();
      window.location.href = dest !== "/" ? dest : "/my-dashboard";
    } else {
      setError(res?.error || "Invalid email or password");
    }
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError("");
    setLoading(true);
    try {
      const res = await challengeApi.login({ email, password });
      finishLogin(res);
    } catch (err) {
      setError(err.message || "Invalid email or password");
    } finally {
      setLoading(false);
    }
  };

  return (
    <AuthLayout
      icon={LogIn}
      title="Welcome back"
      subtitle="Log in to enter challenges, vote and track your entries."
      footer={
        <>
          Don't have an account?{" "}
            <Link
              to={"/register" + (returnTo !== "/" ? "?returnTo=" + encodeURIComponent(returnTo) : "")}
              className="text-primary font-medium hover:underline"
            >
              Create one
            </Link>
        </>
      }
    >
          {error && (
            <div className="mb-4 p-3 rounded-lg bg-destructive/10 text-destructive text-sm">{error}</div>
          )}

          <form onSubmit={handleSubmit} className="space-y-4">
            <div className="space-y-2">
              <Label htmlFor="email">Email</Label>
              <div className="relative">
                <Mail className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-muted-foreground" aria-hidden="true" />
                <Input
                  id="email"
                  type="email"
                  autoComplete="email"
                  autoFocus
                  placeholder="you@example.com"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  className="pl-10 h-12"
                  required
                />
              </div>
            </div>
            <div className="space-y-2">
              <div className="flex items-center justify-between">
                <Label htmlFor="password">Password</Label>
                <Link to="/forgot-password" className="text-xs text-primary hover:underline">Forgot password?</Link>
              </div>
              <div className="relative">
                <Lock className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-muted-foreground" aria-hidden="true" />
                <Input
                  id="password"
                  type="password"
                  autoComplete="current-password"
                  placeholder="••••••••"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  className="pl-10 h-12"
                  required
                />
              </div>
            </div>
            <button
              type="submit"
              disabled={loading}
              className="inline-flex w-full h-12 items-center justify-center gap-2 rounded-xl grad-bg text-sm font-bold text-white shadow-lg shadow-purple-900/40 transition hover:-translate-y-0.5 disabled:translate-y-0 disabled:opacity-60"
            >
              {loading ? (
                <><Loader2 className="w-4 h-4 animate-spin" /> Logging in...</>
              ) : (
                <>Log in <ArrowRight className="h-4 w-4" /></>
              )}
            </button>
          </form>
          <GoogleSignInButton />
    </AuthLayout>
  );
}