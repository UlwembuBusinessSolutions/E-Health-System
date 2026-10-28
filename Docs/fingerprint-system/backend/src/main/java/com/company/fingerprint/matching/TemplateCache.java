package com.company.fingerprint.matching;

import com.company.fingerprint.domain.Finger;
import com.machinezoo.sourceafis.FingerprintTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * All enrolled templates, decrypted, in memory. Identification ("who is this?") has to
 * compare against everyone, so this is what makes it fast. Thousands of templates
 * take only a few tens of MB.
 */
@Component
public class TemplateCache {

    public record Entry(long recordId, String userId, Finger finger, FingerprintTemplate template) {}

    private final Map<Long, Entry> entries = new ConcurrentHashMap<>();

    public void put(Entry entry) {
        entries.put(entry.recordId(), entry);
    }

    public void remove(long recordId) {
        entries.remove(recordId);
    }

    public List<Entry> forUser(String userId) {
        return entries.values().stream().filter(e -> e.userId().equals(userId)).toList();
    }

    public Collection<Entry> all() {
        return entries.values();
    }

    public int size() {
        return entries.size();
    }
}
