package com.example.application;

import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.outbound.OutboundRequest;
import com.example.domain.outbound.OutboundRequestStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

public class InMemoryOutboundStore implements OutboundRequestStore {

    private static final ObjectMapper JSON = new ObjectMapper();
    public final Map<UUID, OutboundRequest> rows = new LinkedHashMap<>();
    public final Map<UUID, Instant> updatedAt = new LinkedHashMap<>();
    public Instant clockNow = Instant.EPOCH;
    public final Map<UUID, Instant> createdAt = new LinkedHashMap<>();

    @Override
    public Registration register(NewOutboundRequest r, String actor) {
        for (OutboundRequest row : rows.values()) {
            if (row.requestKey().equals(r.requestKey())) {
                return new Registration(row.requestId(), false);
            }
        }
        UUID id = UUID.randomUUID();
        createdAt.put(id, clockNow);
        put(new OutboundRequest(id, r.requestKey(), r.type(), r.refundId(), r.paymentOrderNo(), r.payload(),
            OutboundRequestStatus.PENDING, 0, null, null, null));
        return new Registration(id, true);
    }

    @Override
    public boolean hasRecentRegistrationNotice(String email, Instant since) {
        return rows.values().stream().anyMatch(row -> row.payload().contains("\"template\":\"M-00002\"")
            && row.payload().contains("\"to\":\"" + email + "\"")
            && createdAt.get(row.requestId()).isAfter(since));
    }

    @Override
    public int withdrawMemberMailRequests(long memberId, String email, Instant now, String actor) {
        int changed = 0;
        for (OutboundRequest request : new ArrayList<>(rows.values())) {
            boolean memberRegistration = request.payload().contains("\"template\":\"M-00001\"")
                && request.payload().contains("\"memberId\":" + memberId);
            boolean existingNotice = request.payload().contains("\"template\":\"M-00002\"")
                && request.payload().contains("\"to\":\"" + email + "\"");
            if (request.type() == com.example.domain.code.OutboundRequestType.MAIL
                && (memberRegistration || existingNotice)) {
                boolean done = request.status() == OutboundRequestStatus.DONE;
                OutboundRequest scrubbed = new OutboundRequest(request.requestId(), request.requestKey(),
                    request.type(), request.refundId(), request.paymentOrderNo(), stripPersonalData(request.payload()),
                    OutboundRequestStatus.DONE, request.attemptCount(), request.nextAttemptAt(),
                    done ? request.resultCode() : "SKIPPED_WITHDRAWN",
                    done ? request.completedAt() : now);
                put(scrubbed);
                changed++;
            }
        }
        return changed;
    }

    private static String stripPersonalData(String payload) {
        try {
            ObjectNode node = (ObjectNode) JSON.readTree(payload);
            node.remove(List.of("to", "lastName", "firstName", "email"));
            return JSON.writeValueAsString(node);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void put(OutboundRequest row) {
        rows.put(row.requestId(), row);
        updatedAt.put(row.requestId(), clockNow);
    }

    @Override
    public Optional<OutboundRequest> find(UUID id) {
        return Optional.ofNullable(rows.get(id));
    }

    private boolean due(OutboundRequest r, Instant now) {
        return (r.status() == OutboundRequestStatus.PENDING || r.status() == OutboundRequestStatus.RETRY)
            && (r.nextAttemptAt() == null || !r.nextAttemptAt().isAfter(now));
    }

    @Override
    public Optional<OutboundRequest> claim(UUID id, Instant now, String actor) {
        OutboundRequest r = rows.get(id);
        if (r == null || !due(r, now)) {
            return Optional.empty();
        }
        OutboundRequest n = new OutboundRequest(id, r.requestKey(), r.type(), r.refundId(), r.paymentOrderNo(),
            r.payload(), OutboundRequestStatus.SENDING, r.attemptCount() + 1, r.nextAttemptAt(), r.resultCode(),
            r.completedAt());
        put(n);
        return Optional.of(n);
    }

    @Override
    public List<UUID> findDue(Instant now, int limit) {
        return rows.values().stream().filter(r -> due(r, now)).limit(limit).map(OutboundRequest::requestId)
            .toList();
    }

    private boolean change(UUID id, OutboundRequestStatus from, OutboundRequestStatus to, Instant next,
                           String code, Instant completed) {
        OutboundRequest r = rows.get(id);
        if (r == null || r.status() != from) {
            return false;
        }
        String payload = to == OutboundRequestStatus.DONE
            && r.payload().contains("\"template\":\"M-00012\"") ? stripPersonalData(r.payload()) : r.payload();
        put(new OutboundRequest(id, r.requestKey(), r.type(), r.refundId(), r.paymentOrderNo(), payload, to,
            r.attemptCount(), next != null ? next : r.nextAttemptAt(), code != null ? code : r.resultCode(),
            completed != null ? completed : r.completedAt()));
        return true;
    }

    @Override
    public boolean markDone(UUID id, Instant now, String code, String actor) {
        return change(id, OutboundRequestStatus.SENDING, OutboundRequestStatus.DONE, null, code, now);
    }

    @Override
    public boolean markRetry(UUID id, Instant next, String code, String actor) {
        return change(id, OutboundRequestStatus.SENDING, OutboundRequestStatus.RETRY, next, code, null);
    }

    @Override
    public boolean markStopped(UUID id, String code, String actor) {
        return change(id, OutboundRequestStatus.SENDING, OutboundRequestStatus.STOPPED, null, code, null);
    }

    @Override
    public boolean markUnknown(UUID id, String code, String actor) {
        return change(id, OutboundRequestStatus.SENDING, OutboundRequestStatus.UNKNOWN, null, code, null);
    }

    @Override
    public boolean resolveUnknownAsDone(UUID id, Instant now, String actor) {
        return change(id, OutboundRequestStatus.UNKNOWN, OutboundRequestStatus.DONE, null, null, now);
    }

    @Override
    public boolean markHandled(UUID id, Instant now, String actor) {
        OutboundRequest request = rows.get(id);
        if (request == null || request.status() != OutboundRequestStatus.STOPPED
            && request.status() != OutboundRequestStatus.UNKNOWN) {
            return false;
        }
        put(new OutboundRequest(id, request.requestKey(), request.type(), request.refundId(),
            request.paymentOrderNo(), request.payload().contains("\"template\":\"M-00012\"")
                ? stripPersonalData(request.payload()) : request.payload(),
            request.status(), request.attemptCount(), request.nextAttemptAt(), request.resultCode(),
            request.completedAt()));
        return true;
    }

    @Override
    public boolean resolveUnknownAsRetry(UUID id, Instant now, String actor) {
        return change(id, OutboundRequestStatus.UNKNOWN, OutboundRequestStatus.RETRY, now, null, null);
    }

    @Override
    public int markInterruptedAsUnknown(Instant threshold, Instant now, String actor) {
        int n = 0;
        for (UUID id : new ArrayList<>(rows.keySet())) {
            if (rows.get(id).status() == OutboundRequestStatus.SENDING && updatedAt.get(id).isBefore(threshold)
                && change(id, OutboundRequestStatus.SENDING, OutboundRequestStatus.UNKNOWN, null, null, null)) {
                n++;
            }
        }
        return n;
    }
}
