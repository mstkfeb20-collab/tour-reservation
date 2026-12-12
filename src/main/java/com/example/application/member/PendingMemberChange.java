package com.example.application.member;

import com.example.domain.member.NewMember;
import java.util.Optional;

/** Validated profile values and password hashes retained between confirmation and update. */
public record PendingMemberChange(NewMember profile, Optional<String> expectedPasswordHash,
                                  Optional<String> newPasswordHash) {
}
