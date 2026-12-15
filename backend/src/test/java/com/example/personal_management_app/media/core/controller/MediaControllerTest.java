package com.example.personal_management_app.media.core.controller;

import com.example.personal_management_app.core.config.SecurityConfig;
import com.example.personal_management_app.core.exception.GlobalExceptionHandler;
import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.media.core.dtos.PresignUploadResponse;
import com.example.personal_management_app.media.core.exception.MediaAccessDeniedException;
import com.example.personal_management_app.media.core.exception.MediaNotReadyException;
import com.example.personal_management_app.media.core.exception.MediaSpecificExceptionHandler;
import com.example.personal_management_app.media.core.service.MediaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = MediaController.class)
@Import({SecurityConfig.class, MediaSpecificExceptionHandler.class, GlobalExceptionHandler.class})
class MediaControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MediaService mediaService;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void presignUpload_shouldReturnUnauthorized_whenUnauthenticated() throws Exception {
        mockMvc.perform(post("/media/presign-upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"AVATAR\",\"mimeType\":\"image/jpeg\",\"sizeBytes\":1024}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void presignUpload_shouldReturnOk_whenAuthenticatedAndValid() throws Exception {
        UUID mediaId = UUID.randomUUID();
        when(mediaService.presignUpload(any())).thenReturn(new PresignUploadResponse(
                mediaId,
                "media://" + mediaId,
                "https://r2.example/put",
                Map.of("Content-Type", "image/jpeg", "Content-Length", "1024"),
                OffsetDateTime.now().plusMinutes(10)
        ));

        mockMvc.perform(post("/media/presign-upload")
                        .with(user(UUID.randomUUID().toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"AVATAR\",\"mimeType\":\"image/jpeg\",\"sizeBytes\":1024}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.mediaId").value(mediaId.toString()))
                .andExpect(jsonPath("$.data.mediaRef").value("media://" + mediaId))
                .andExpect(jsonPath("$.data.uploadUrl").value("https://r2.example/put"));
    }

    @Test
    void presignUpload_shouldReturnBadRequest_whenSizeIsInvalid() throws Exception {
        mockMvc.perform(post("/media/presign-upload")
                        .with(user(UUID.randomUUID().toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"AVATAR\",\"mimeType\":\"image/jpeg\",\"sizeBytes\":0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void presignDownload_shouldReturnConflict_whenMediaNotReady() throws Exception {
        UUID mediaId = UUID.randomUUID();
        when(mediaService.presignDownload(mediaId)).thenThrow(new MediaNotReadyException(mediaId.toString()));

        mockMvc.perform(get("/media/{id}/presign-download", mediaId)
                        .with(user(UUID.randomUUID().toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void presignDownload_shouldReturnForbidden_whenAccessDenied() throws Exception {
        UUID mediaId = UUID.randomUUID();
        when(mediaService.presignDownload(mediaId))
                .thenThrow(new MediaAccessDeniedException("Forbidden"));

        mockMvc.perform(get("/media/{id}/presign-download", mediaId)
                        .with(user(UUID.randomUUID().toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }
}
