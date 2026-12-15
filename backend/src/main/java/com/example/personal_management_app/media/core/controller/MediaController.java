package com.example.personal_management_app.media.core.controller;

import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.media.core.dtos.BatchPresignDownloadRequest;
import com.example.personal_management_app.media.core.dtos.BatchPresignDownloadResponse;
import com.example.personal_management_app.media.core.dtos.ConfirmMediaResponse;
import com.example.personal_management_app.media.core.dtos.PresignDownloadResponse;
import com.example.personal_management_app.media.core.dtos.PresignUploadRequest;
import com.example.personal_management_app.media.core.dtos.PresignUploadResponse;
import com.example.personal_management_app.media.core.service.MediaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/media")
@RequiredArgsConstructor
public class MediaController {

    private final MediaService mediaService;

    @PostMapping("/presign-upload")
    public ResponseEntity<RestApiResponse<PresignUploadResponse>> presignUpload(
            @Valid @RequestBody PresignUploadRequest request) {
        PresignUploadResponse response = mediaService.presignUpload(request);
        return RestApiResponse.success(response, "Presigned upload URL generated");
    }

    @PostMapping("/{id}/confirm")
    public ResponseEntity<RestApiResponse<ConfirmMediaResponse>> confirmUpload(@PathVariable UUID id) {
        ConfirmMediaResponse response = mediaService.confirmUpload(id);
        return RestApiResponse.success(response, "Media upload confirmed");
    }

    @GetMapping("/{id}/presign-download")
    public ResponseEntity<RestApiResponse<PresignDownloadResponse>> presignDownload(@PathVariable UUID id) {
        PresignDownloadResponse response = mediaService.presignDownload(id);
        return RestApiResponse.success(response, "Presigned download URL generated");
    }

    @PostMapping("/presign-downloads")
    public ResponseEntity<RestApiResponse<BatchPresignDownloadResponse>> presignDownloads(
            @Valid @RequestBody BatchPresignDownloadRequest request) {
        BatchPresignDownloadResponse response = mediaService.presignDownloads(request);
        return RestApiResponse.success(response, "Presigned download URLs generated");
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<RestApiResponse<Void>> deleteMedia(@PathVariable UUID id) {
        mediaService.deleteMedia(id);
        return RestApiResponse.success("Media deleted successfully");
    }
}
