package com.example.domain.job;

import java.time.Instant;
import java.util.List;

public interface FilePurgeTarget {

    String name();

    List<String> expired(Instant asOf, int limit);

    void delete(String file);
}
