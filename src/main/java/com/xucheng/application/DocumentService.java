package com.xucheng.application;

import com.xucheng.application.exception.DocumentNotFoundException;
import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.domain.DocumentRecord;
import com.xucheng.domain.DocumentStatus;
import com.xucheng.persistence.DocumentRepository;
import com.xucheng.storage.FileStorage;
import com.xucheng.config.XuchengProperties;
import com.xucheng.support.CursorCodec;
import java.io.InputStream;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentService {

    public static final String DEFAULT_TENANT = "default";
    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final DocumentRepository documentRepository;
    private final FileStorage fileStorage;
    private final CursorCodec cursorCodec;
    private final Clock clock;
    private final XuchengProperties properties;

    public DocumentService(DocumentRepository documentRepository, FileStorage fileStorage,
            CursorCodec cursorCodec, Clock clock, XuchengProperties properties) {
        this.documentRepository = documentRepository;
        this.fileStorage = fileStorage;
        this.cursorCodec = cursorCodec;
        this.clock = clock;
        this.properties = properties;
    }

    public record UploadResult(boolean created, DocumentRecord document) {
    }

    public UploadResult upload(String tenantId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidTaskRequestException("file is required and must not be empty");
        }
        String tenant = normalizeTenant(tenantId);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw new InvalidTaskRequestException("failed to read uploaded file: " + e.getMessage());
        }
        validateUpload(file.getOriginalFilename(), bytes.length);
        String contentHash = sha256Hex(bytes);

        Optional<DocumentRecord> existing = documentRepository.findByTenantAndHash(tenant, contentHash);
        if (existing.isPresent()) {
            return new UploadResult(false, existing.get());
        }

        String id = UUID.randomUUID().toString();
        String storageKey = id + extensionOf(file.getOriginalFilename());
        fileStorage.store(storageKey, bytes);

        Instant now = clock.instant();
        DocumentRecord document = new DocumentRecord(
                id, tenant, safeFilename(file.getOriginalFilename()), file.getContentType(), bytes.length,
                contentHash, storageKey, DocumentStatus.UPLOADED, null, null, null, null, now, now);
        try {
            documentRepository.insert(document);
        } catch (DuplicateKeyException race) {
            DocumentRecord concurrent = documentRepository.findByTenantAndHash(tenant, contentHash)
                    .orElseThrow(() -> race);
            return new UploadResult(false, concurrent);
        }
        return new UploadResult(true, document);
    }

    public DocumentRecord get(String documentId) {
        return documentRepository.findById(documentId)
                .orElseThrow(() -> new DocumentNotFoundException(documentId));
    }

    public InputStream openContent(String documentId) {
        DocumentRecord document = get(documentId);
        return fileStorage.load(document.storageKey());
    }

    public void markProcessing(String documentId, String taskId) {
        documentRepository.markProcessing(documentId, taskId, clock.instant());
    }

    public void markReady(String documentId, String resultJson) {
        documentRepository.markReady(documentId, resultJson, clock.instant());
    }

    public void markFailed(String documentId, String errorCode, String errorMessage) {
        documentRepository.markFailed(documentId, errorCode, errorMessage, clock.instant());
    }

    public Page list(String tenantId, String cursor, Integer limit) {
        int pageSize = limit == null || limit < 1 ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        CursorCodec.Decoded decoded = cursorCodec.decode(cursor).orElse(null);
        List<DocumentRecord> rows = documentRepository.findPage(
                normalizeTenant(tenantId),
                decoded == null ? null : decoded.timestamp(),
                decoded == null ? null : decoded.id(),
                pageSize + 1);
        String nextCursor = null;
        if (rows.size() > pageSize) {
            rows = rows.subList(0, pageSize);
            DocumentRecord last = rows.get(rows.size() - 1);
            nextCursor = cursorCodec.encode(last.createdAt(), last.id());
        }
        return new Page(rows, nextCursor);
    }

    public record Page(List<DocumentRecord> items, String nextCursor) {
    }

    private String normalizeTenant(String tenantId) {
        return tenantId == null || tenantId.isBlank() ? DEFAULT_TENANT : tenantId.trim();
    }

    private void validateUpload(String filename, long size) {
        if (size > properties.getStorage().getMaxBytes()) {
            throw new InvalidTaskRequestException(
                    "file exceeds max size of " + properties.getStorage().getMaxBytes() + " bytes");
        }
        List<String> allowed = properties.getStorage().getAllowedExtensions();
        if (allowed == null || allowed.isEmpty()) {
            return;
        }
        String ext = extensionOf(filename).replaceFirst("^\\.", "");
        boolean accepted = !ext.isEmpty() && allowed.stream().anyMatch(a -> a.equalsIgnoreCase(ext));
        if (!accepted) {
            throw new InvalidTaskRequestException(
                    "unsupported file extension: " + (ext.isEmpty() ? "(none)" : ext)
                            + "; allowed: " + String.join(",", allowed));
        }
    }

    private String safeFilename(String name) {
        if (name == null || name.isBlank()) {
            return "upload";
        }
        String trimmed = name.replaceAll("[\\r\\n]", "").trim();
        return trimmed.length() > 300 ? trimmed.substring(0, 300) : trimmed;
    }

    private String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        String ext = name.substring(dot);
        return ext.matches("\\.[A-Za-z0-9]{1,10}") ? ext.toLowerCase() : "";
    }

    private String sha256Hex(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content);
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}