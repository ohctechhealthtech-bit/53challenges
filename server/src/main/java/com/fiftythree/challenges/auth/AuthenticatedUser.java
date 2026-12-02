package com.fiftythree.challenges.auth;

/** Someone whose password (or Google sign-in) this site has just checked. */
public record AuthenticatedUser(String email, String name, String uid) {}
