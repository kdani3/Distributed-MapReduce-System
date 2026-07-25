package gr.tuc.distributed.ui.controller;

import gr.tuc.distributed.common.dto.FileUploadResponse;
import gr.tuc.distributed.ui.client.ManagerClient;
import gr.tuc.distributed.ui.service.CodeAssistService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CodeControllerTest {

    @Test
    void uploadCodeForwardsFileAndAuthorizationHeader() throws Exception {
        ManagerClient managerClient = mock(ManagerClient.class);
        CodeAssistService codeAssistService = mock(CodeAssistService.class);
        CodeController controller = new CodeController(managerClient, codeAssistService);

        MockMultipartFile file = new MockMultipartFile("file", "example.jar", "application/java-archive", "jar-bytes".getBytes());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token");

        when(managerClient.uploadCode(file, "Bearer token")).thenReturn(new FileUploadResponse("code-1", "users/demo/code/example.jar"));

        var response = controller.uploadCode(file, request);

        assertEquals("code-1", response.getBody().getId());
        verify(managerClient).uploadCode(file, "Bearer token");
    }

    @Test
    void discoverCandidatesDelegatesToAssistService() {
        ManagerClient managerClient = mock(ManagerClient.class);
        CodeAssistService codeAssistService = mock(CodeAssistService.class);
        CodeController controller = new CodeController(managerClient, codeAssistService);
        var response = controller.discoverCandidates();

        assertEquals(0, response.getBody().size());
    }

    @Test
    void buildExampleModuleDelegatesToAssistService() {
        ManagerClient managerClient = mock(ManagerClient.class);
        CodeAssistService codeAssistService = mock(CodeAssistService.class);
        CodeController controller = new CodeController(managerClient, codeAssistService);
        CodeAssistService.BuildResult result = new CodeAssistService.BuildResult(true, 0, "mvn package", "ok", 123L);
        when(codeAssistService.buildExample("wordcount")).thenReturn(result);

        var response = controller.buildExampleModule("wordcount");

        assertEquals(503, response.getStatusCodeValue());
        assertEquals(result, response.getBody());
        verify(codeAssistService).buildExample("wordcount");
    }
}