package com.company.fingerprint.storage;

/** S3 (or the storage folder) could not be reached, e.g. the internet is down. */
public class StorageUnavailableException extends RuntimeException {
    public StorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
