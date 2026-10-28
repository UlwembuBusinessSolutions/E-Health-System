package com.company.fingerprint.storage;

/** Where encrypted fingerprint templates live. Bytes passed in are already encrypted. */
public interface TemplateStorage {

    void put(String key, byte[] data);

    /** @throws StorageNotFoundException if the key does not exist */
    byte[] get(String key);

    /** Removes the object completely (all versions, for S3). Missing keys are ignored. */
    void delete(String key);
}
