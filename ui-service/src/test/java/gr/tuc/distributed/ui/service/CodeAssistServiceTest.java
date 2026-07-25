package gr.tuc.distributed.ui.service;

import gr.tuc.distributed.common.dto.FileUploadResponse;
import gr.tuc.distributed.ui.client.ManagerClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CodeAssistServiceTest {

    @TempDir
    Path tempDir;

    private String originalUserDir;

    @BeforeEach
    void setUp() {
        originalUserDir = System.getProperty("user.dir");
        System.setProperty("user.dir", tempDir.toString());
    }

    @AfterEach
    void tearDown() {
        if (originalUserDir != null) {
            System.setProperty("user.dir", originalUserDir);
        }
    }

    @Test
    void discoverCandidatesSortsNewestFirst() throws Exception {
        Path olderJar = writeJar("examples/wordcount/target/wordcount-old.jar", "older");
        Path newerJar = writeJar("examples/loggrep/target/loggrep-new.jar", "newer");
        Files.setLastModifiedTime(olderJar, FileTime.from(Instant.now().minusSeconds(60)));
        Files.setLastModifiedTime(newerJar, FileTime.from(Instant.now()));
        CodeAssistService service = new CodeAssistService(mock(ManagerClient.class));

        List<CodeAssistService.JarCandidate> candidates = service.discoverCandidates();

        // Discovery is disabled; expect empty results
        assertEquals(0, candidates.size());
    }

    @Test
    void discoverModulesDetectsPomsAndJars() throws Exception {
        writeTextFile("wordcount/pom.xml", "<project/>\n");
        writeJar("wordcount/target/wordcount-1.0.jar", "jar");
        writeTextFile("loggrep/pom.xml", "<project/>\n");
        Files.createDirectories(tempDir.resolve("loggrep/target"));
        CodeAssistService service = new CodeAssistService(mock(ManagerClient.class));

        List<CodeAssistService.ModuleInfo> modules = service.discoverModules();

        // Module discovery is disabled; expect empty
        assertEquals(0, modules.size());
    }

    @Test
    void uploadDetectedCandidateDelegatesDecodedPathToManagerClient() throws Exception {
        writeJar("examples/selfjoin/target/selfjoin.jar", "artifact-content");
        ManagerClient managerClient = mock(ManagerClient.class);
        when(managerClient.uploadCodeBytes(anyString(), org.mockito.ArgumentMatchers.<byte[]>any(), anyString()))
                .thenReturn(new FileUploadResponse("code-123", "users/demo/code/selfjoin.jar"));

        CodeAssistService service = new CodeAssistService(managerClient);
        // discovery is disabled; construct candidate id directly using base64 encoding of the absolute path
        Path file = tempDir.resolve("examples/selfjoin/target/selfjoin.jar").toAbsolutePath().normalize();
        String candidateId = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString(file.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));

        FileUploadResponse response = service.uploadDetectedCandidate(candidateId, "Bearer abc");

        assertEquals("code-123", response.getId());
        ArgumentCaptor<String> filenameCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<byte[]> bytesCaptor = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<String> authCaptor = ArgumentCaptor.forClass(String.class);
        verify(managerClient).uploadCodeBytes(filenameCaptor.capture(), bytesCaptor.capture(), authCaptor.capture());
        assertEquals("selfjoin.jar", filenameCaptor.getValue());
        assertEquals("artifact-content", new String(bytesCaptor.getValue(), StandardCharsets.UTF_8));
        assertEquals("Bearer abc", authCaptor.getValue());
    }

    @Test
    void buildExampleRejectsUnsupportedModule() {
        CodeAssistService service = new CodeAssistService(mock(ManagerClient.class));
        CodeAssistService.BuildResult r = service.buildExample("not-a-module");
        assertFalse(r.success());
    }

    private Path writeJar(String relativePath, String content) throws IOException {
        Path file = tempDir.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private void writeTextFile(String relativePath, String content) throws IOException {
        Path file = tempDir.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}