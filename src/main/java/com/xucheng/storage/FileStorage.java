package com.xucheng.storage;

import java.io.InputStream;

/**
 * Storage abstraction for uploaded document bytes. The default implementation stores files on the
 * local filesystem; an S3/MinIO adapter can replace it without touching the document domain.
 */
public interface FileStorage {

    void store(String key, byte[] content);

    InputStream load(String key);

    void delete(String key);
}