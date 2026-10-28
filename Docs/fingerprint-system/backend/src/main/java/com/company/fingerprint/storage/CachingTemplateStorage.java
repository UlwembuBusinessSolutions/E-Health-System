package com.company.fingerprint.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Keeps a copy of every (already encrypted) template on the local server's disk.
 *
 *  - Verification and identification read from disk, so they are fast and keep
 *    working at reception even when the internet / S3 is down.
 *  - S3 stays the master copy and backup: new enrollments go to S3 first, and a
 *    template missing from the cache is downloaded from S3 and cached.
 */
public class CachingTemplateStorage implements TemplateStorage {

    private static final Logger log = LoggerFactory.getLogger(CachingTemplateStorage.class);

    private final TemplateStorage primary;
    private final LocalTemplateStorage cache;

    public CachingTemplateStorage(TemplateStorage primary, Path cacheDir) {
        this.primary = primary;
        this.cache = new LocalTemplateStorage(cacheDir);
    }

    @Override
    public void put(String key, byte[] data) {
        primary.put(key, data);          // S3 first: if this fails, the enrollment fails cleanly
        cache.put(key, data);
    }

    @Override
    public byte[] get(String key) {
        try {
            return cache.get(key);
        } catch (StorageNotFoundException missing) {
            byte[] data = primary.get(key);
            cache.put(key, data);
            log.debug("Cached {} from primary storage", key);
            return data;
        }
    }

    @Override
    public void delete(String key) {
        primary.delete(key);
        cache.delete(key);
    }
}
