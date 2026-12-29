package org.ecosphere.srg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.*;

@Component
final class ReportStore {
    record Ready(UUID id, Instant expiresAt) {}

    record Report(byte[] html, byte[] pdf, Instant expiry) {
        long bytes() {
            return (long) html.length + pdf.length;
        }
    }

    /** Reports kept at once, whatever their size. */
    static final int MAX_REPORTS = 48;

    private final Map<UUID, Report> entries = new LinkedHashMap<>();
    private final long max, ttl;
    private long used;

    ReportStore(@Value("${srg.cache-bytes}") long max, @Value("${srg.ttl-seconds}") long ttl) {
        this.max = max;
        this.ttl = ttl;
    }

    synchronized Ready save(byte[] html, byte[] pdf) {
        expire();
        var id = UUID.randomUUID();
        var expiry = Instant.now().plusSeconds(ttl);
        var doc = new Report(html, pdf, expiry);
        if (doc.bytes() > max)
            throw new Problem(413, "REPORT_LIMIT", "Report exceeds the local storage limit.");
        var it = entries.values().iterator();
        while (it.hasNext() && (used + doc.bytes() > max || entries.size() >= MAX_REPORTS)) {
            used -= it.next().bytes();
            it.remove();
        }
        entries.put(id, doc);
        used += doc.bytes();
        return new Ready(id, expiry);
    }

    synchronized Report get(UUID id) {
        expire();
        var doc = entries.get(id);
        if (doc == null)
            throw new Problem(
                    410,
                    "REPORT_GONE",
                    "This report has expired or was cleared. Generate it again.");
        return doc;
    }

    @Scheduled(fixedDelay = 30000)
    synchronized void expire() {
        var now = Instant.now();
        var it = entries.values().iterator();
        while (it.hasNext()) {
            var doc = it.next();
            if (!now.isBefore(doc.expiry())) {
                used -= doc.bytes();
                it.remove();
            }
        }
    }
}
