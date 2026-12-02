import React, { createContext, useState, useContext, useEffect } from 'react';
import { base44 } from '@/api/base44Client';
import { adoptLegacySession, clearSessionToken } from '@/lib/customSession';
import { clearRequestCache } from '@/lib/requestCache';

// Who is signed in comes from the server only: authSession reads the
// HttpOnly session cookie and the role from the user table. Nothing about the
// session is kept in browser storage, so nothing there can be read by a
// script or edited to change what the page shows.
//
// (Base44 platform sign-in — the public-settings check and base44.auth.me()
// against the platform — is no longer used: every sign-in is this site's own.)

const AuthContext = createContext();

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(null);
  const [isAuthenticated, setIsAuthenticated] = useState(false);
  const [isLoadingAuth, setIsLoadingAuth] = useState(true);
  const [authChecked, setAuthChecked] = useState(false);
  // Kept for components that still read them; there is no platform gate now.
  const isLoadingPublicSettings = false;
  const authError = null;
  const appPublicSettings = null;

  const applyUser = (u) => {
    setUser(u);
    setIsAuthenticated(!!u);
    setAuthChecked(true);
    setIsLoadingAuth(false);
  };

  const checkUserAuth = async () => {
    try {
      applyUser(await base44.auth.me().catch(() => null));
    } catch {
      applyUser(null);
    }
  };

  const checkAppState = async () => {
    setIsLoadingAuth(true);
    // A browser that signed in before the cookie existed still holds its
    // token in localStorage: move it into the cookie once, then delete it.
    await adoptLegacySession();
    await checkUserAuth();
  };

  useEffect(() => {
    checkAppState();
  }, []);

  // Called by the sign-in pages once the server has set the cookie. The
  // profile they pass is shown at once; the server's answer (with the real
  // role) replaces it a moment later.
  const setChallengeApiSession = (u) => {
    clearSessionToken();
    if (u) applyUser({ ...u, role: 'user' });
    checkUserAuth();
  };

  const clearChallengeApiSession = () => {
    clearSessionToken();
    // The in-memory request cache belongs to whoever was signed in. Most of
    // what it holds is public, but not all of it: an admin's cached copy
    // served to the next person would show them drafts.
    clearRequestCache();
    setUser(null);
    setIsAuthenticated(false);
  };

  const logout = async (shouldRedirect = true) => {
    clearChallengeApiSession();
    // Ends the session on the server: its id is revoked and the cookie
    // cleared, so a copied cookie stops working too.
    await base44.auth.logout();
    if (shouldRedirect) window.location.href = '/';
  };

  const navigateToLogin = (returnPath) => {
    // Send unauthenticated users to the in-app custom login page (with a
    // returnTo so they land back where they started — or at `returnPath`,
    // e.g. the exact entry they wanted to vote for). No-op when already on
    // an auth route to avoid a redirect loop.
    const p = window.location.pathname;
    const authRoutes = ['/login', '/register', '/forgot-password', '/reset-password'];
    if (authRoutes.includes(p)) return;
    const target = typeof returnPath === 'string' && returnPath.startsWith('/') ? returnPath : window.location.href;
    window.location.href = `/login?returnTo=${encodeURIComponent(target)}`;
  };

  return (
    <AuthContext.Provider value={{ 
      user, 
      isAuthenticated, 
      isLoadingAuth,
      isLoadingPublicSettings,
      authError,
      appPublicSettings,
      authChecked,
      logout,
      navigateToLogin,
      checkUserAuth,
      checkAppState,
      setChallengeApiSession,
      clearChallengeApiSession
    }}>
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
};