package com.company.fingerprint.storage;

public class StorageNotFoundException extends RuntimeException {
    public StorageNotFoundException(String key) {
        super("No stored object for key " + key);
    }
}
