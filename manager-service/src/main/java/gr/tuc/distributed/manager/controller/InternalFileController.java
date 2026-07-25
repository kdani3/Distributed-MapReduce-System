package gr.tuc.distributed.manager.controller;

import gr.tuc.distributed.common.dto.FileUploadResponse;
import gr.tuc.distributed.manager.service.FileService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/internal/files")
@RequiredArgsConstructor
public class InternalFileController {

    private final FileService fileService;

    @PostMapping("/data")
    public ResponseEntity<FileUploadResponse> uploadData(
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {

        return ResponseEntity.ok(fileService.uploadData(file, jwt.getSubject()));
    }

    @PostMapping("/code")
    public ResponseEntity<FileUploadResponse> uploadCode(
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {

        return ResponseEntity.ok(fileService.uploadCode(file, jwt.getSubject()));
    }

    @GetMapping("/code/recent")
    public ResponseEntity<java.util.List<FileUploadResponse>> recentCode(
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(fileService.listRecentCode(jwt.getSubject()));
    }

    @GetMapping("/code/{id}/presign")
    public ResponseEntity<java.util.Map<String, String>> presignCode(
            @PathVariable String id,
            @RequestParam(defaultValue = "300") int expirySeconds,
            @AuthenticationPrincipal Jwt jwt) {
        try {
            java.util.UUID fileId = java.util.UUID.fromString(id);
            String url = fileService.presignFile(fileId, jwt.getSubject(), expirySeconds);
            if (url == null) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(java.util.Map.of("url", url));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(java.util.Map.of("error", "invalid id"));
        }
    }
}
