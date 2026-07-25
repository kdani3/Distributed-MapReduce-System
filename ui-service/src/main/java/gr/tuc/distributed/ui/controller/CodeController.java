package gr.tuc.distributed.ui.controller;

import gr.tuc.distributed.common.dto.FileUploadResponse;
import gr.tuc.distributed.ui.client.ManagerClient;
import gr.tuc.distributed.ui.service.CodeAssistService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.core.io.Resource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/code")
@RequiredArgsConstructor
public class CodeController {

    private final ManagerClient managerClient;
    private final CodeAssistService codeAssistService;

    /**
     * POST /api/v1/code
     * Upload mapper/reducer code (.jar). Returns a codeId.
     */
    @PostMapping(consumes = "multipart/form-data")
    public ResponseEntity<FileUploadResponse> uploadCode(
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request) throws IOException {

        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            return ResponseEntity.badRequest().body(null);
        }

        FileUploadResponse resp = managerClient.uploadCode(file, request.getHeader("Authorization"));
        return ResponseEntity.ok(resp);
    }

    @GetMapping("/uploads")
    public ResponseEntity<java.util.List<gr.tuc.distributed.common.dto.FileUploadResponse>> recentUploads(HttpServletRequest request) {
        var list = managerClient.listRecentCode(request.getHeader("Authorization"));
        return ResponseEntity.ok(list);
    }

    @GetMapping("/uploads/{id}/presign")
    public ResponseEntity<java.util.Map<String, String>> presignUpload(@PathVariable String id, HttpServletRequest request) {
        var map = managerClient.presignCode(id, request.getHeader("Authorization"), 300);
        if (map == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(map);
    }

    /**
     * GET /api/v1/code/assist/candidates
     * Discover recently built .jar artifacts in the local workspace.
     */
    @GetMapping("/assist/candidates")
    public ResponseEntity<java.util.List<CodeAssistService.JarCandidate>> discoverCandidates() {
        // Discovery disabled on server; return empty list
        return ResponseEntity.ok(java.util.List.of());
    }

    /**
     * POST /api/v1/code/assist/candidates/{candidateId}/upload
     * Upload a discovered local jar directly to manager-service as code.
     */
    @PostMapping("/assist/candidates/{candidateId}/upload")
    public ResponseEntity<FileUploadResponse> uploadDetectedCandidate(
            @PathVariable String candidateId,
            HttpServletRequest request) throws IOException {

        return ResponseEntity.ok(
                codeAssistService.uploadDetectedCandidate(candidateId, request.getHeader("Authorization"))
        );
    }

    /**
     * POST /api/v1/code/assist/build?module=wordcount|loggrep|arraylookup
     * Build an example module using Maven and return execution result.
     */
    @PostMapping("/assist/build")
    public ResponseEntity<CodeAssistService.BuildResult> buildExampleModule(
            @RequestParam(defaultValue = "wordcount") String module) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(codeAssistService.buildExample(module));
    }

    /**
     * GET /api/v1/code/assist/modules
     * Discover Maven modules in the workspace (pom.xml present).
     */
    @GetMapping("/assist/modules")
    public ResponseEntity<java.util.List<CodeAssistService.ModuleInfo>> discoverModules() {
        return ResponseEntity.ok(java.util.List.of());
    }

    /**
     * POST /api/v1/code/assist/modules/build
     * Build a specific module by its relative path (as returned by discoverModules).
     */
    @PostMapping("/assist/modules/build")
    public ResponseEntity<CodeAssistService.BuildResult> buildModule(@RequestParam String module) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(codeAssistService.buildModule(module));
    }

    /**
     * POST /api/v1/code/assist/modules/build-container
     * Build a module inside a container. Optional params: timeoutMinutes, memoryLimit, cpus
     */
    @PostMapping("/assist/modules/build-container")
    public ResponseEntity<CodeAssistService.BuildResult> buildModuleContainerized(
            @RequestParam String module,
            @RequestParam(defaultValue = "12") int timeoutMinutes,
            @RequestParam(defaultValue = "1g") String memoryLimit,
            @RequestParam(defaultValue = "1.0") double cpus
    ) {
        return ResponseEntity.ok(codeAssistService.buildModuleContainerized(module, timeoutMinutes, memoryLimit, cpus));
    }

    @PostMapping("/assist/modules/build-k8s")
    public ResponseEntity<gr.tuc.distributed.ui.service.CodeAssistService.BuildResult> buildModuleK8s(
            @RequestParam String module,
            @RequestParam(defaultValue = "12") int timeoutMinutes,
            @RequestParam(defaultValue = "1g") String memoryLimit,
            @RequestParam(defaultValue = "1.0") double cpus,
            @RequestParam(defaultValue = "mapreduce") String namespace
    ) {
        return ResponseEntity.ok(codeAssistService.buildModuleK8s(module, timeoutMinutes, memoryLimit, cpus, namespace));
    }

        /**
         * POST /api/v1/code/assist/artifacts/create?module=...
         * Create a tar.gz artifact of the given module and return an artifactId and download URL.
         */
        @PostMapping("/assist/artifacts/create")
        public ResponseEntity<java.util.Map<String, String>> createModuleArtifact(@RequestParam String module, HttpServletRequest req) {
            var info = codeAssistService.createModuleArtifact(module, req.getHeader("Host"));
            if (info == null) return ResponseEntity.badRequest().body(java.util.Map.of("error", "Could not create artifact"));
            return ResponseEntity.ok(info);
        }

        @GetMapping("/assist/artifacts/{id}")
        public ResponseEntity<Resource> downloadArtifact(@PathVariable String id) throws IOException {
            Path p = codeAssistService.getArtifactPath(id);
            if (p == null || !Files.exists(p)) return ResponseEntity.notFound().build();
            InputStreamResource r = new InputStreamResource(Files.newInputStream(p));
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=artifact.tar.gz")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(r);
        }

        /**
         * POST /api/v1/code/assist/artifacts/upload-result
         * Accepts multipart file(s) with produced jars and stores them in the target module directory.
         */
        @PostMapping(value = "/assist/artifacts/upload-result", consumes = "multipart/form-data")
        public ResponseEntity<java.util.Map<String, String>> uploadBuildResult(@RequestParam("module") String module,
                                                                               @RequestParam("file") MultipartFile file) throws IOException {
            var resp = codeAssistService.storeBuildResult(module, file);
            if (!resp) return ResponseEntity.status(500).body(java.util.Map.of("error", "could not store result"));
            return ResponseEntity.ok(java.util.Map.of("status", "ok"));
        }
}
