package com.example.domain.member;

/** Member profile and its stored password hash. The hash is never presented to the screen. */
public record StoredMember(long memberId, NewMember profile, String passwordHash) {
}
