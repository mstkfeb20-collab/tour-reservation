package com.example.infrastructure.web;

import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Ensures a loaded member-owned record is not returned to a different authenticated member. */
@Component
public class MemberDataAuthorization {

    public void requireOwner(VisitorSession.Current current, Long ownerMemberId) {
        if (current == null || !current.isLoggedIn()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (ownerMemberId == null || !Objects.equals(current.memberId(), ownerMemberId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
