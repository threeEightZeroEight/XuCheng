package com.xucheng.api;

import com.xucheng.api.dto.DocumentListResponse;
import com.xucheng.api.dto.DocumentResponse;
import com.xucheng.application.DocumentService;
import com.xucheng.domain.DocumentRecord;
import java.io.InputStream;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/documents")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestHeader(name = "X-Tenant", required = false) String tenant) {
        DocumentService.UploadResult result = documentService.upload(tenant, file);
        DocumentResponse body = toResponse(result.document());
        return result.created()
                ? ResponseEntity.status(HttpStatus.CREATED).body(body)
                : ResponseEntity.ok(body);
    }

    @GetMapping
    public DocumentListResponse list(
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit,
            @RequestHeader(name = "X-Tenant", required = false) String tenant) {
        DocumentService.Page page = documentService.list(tenant, cursor, limit);
        return new DocumentListResponse(page.items().stream().map(this::toResponse).toList(), page.nextCursor());
    }

    @GetMapping("/{documentId}")
    public DocumentResponse get(@PathVariable String documentId) {
        return toResponse(documentService.get(documentId));
    }

    @GetMapping("/{documentId}/content")
    public ResponseEntity<InputStreamResource> content(@PathVariable String documentId) {
        DocumentRecord document = documentService.get(documentId);
        InputStream input = documentService.openContent(documentId);
        MediaType mediaType = document.contentType() == null || document.contentType().isBlank()
                ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(document.contentType());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"document\"")
                .contentType(mediaType)
                .body(new InputStreamResource(input));
    }

    private DocumentResponse toResponse(DocumentRecord document) {
        return new DocumentResponse(
                document.id(), document.originalFilename(), document.contentType(), document.sizeBytes(),
                document.contentHash(), document.status().name(), document.taskId(), document.createdAt(),
                "/api/v1/documents/" + document.id() + "/content");
    }
}