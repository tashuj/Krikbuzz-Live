package com.krikbuzz.security;

/** The authenticated principal placed in the SecurityContext. */
public record AuthUser(long id, String name, String email, String role) {}
