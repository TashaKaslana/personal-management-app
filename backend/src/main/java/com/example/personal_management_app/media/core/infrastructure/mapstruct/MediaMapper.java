package com.example.personal_management_app.media.core.infrastructure.mapstruct;

import com.example.personal_management_app.media.core.dtos.ConfirmMediaResponse;
import com.example.personal_management_app.media.core.dtos.PresignDownloadResponse;
import com.example.personal_management_app.media.core.infrastructure.persistence.entities.MediaAsset;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.time.OffsetDateTime;
import java.util.UUID;

@Mapper(componentModel = "spring")
public interface MediaMapper {

    String MEDIA_URI_PREFIX = "media://";

    @Mapping(target = "mediaId", source = "id")
    @Mapping(target = "mediaRef", expression = "java(toMediaRef(asset.getId()))")
    ConfirmMediaResponse toConfirmResponse(MediaAsset asset);

    @Mapping(target = "mediaId", source = "asset.id")
    @Mapping(target = "mediaRef", expression = "java(toMediaRef(asset.getId()))")
    @Mapping(target = "downloadUrl", source = "downloadUrl")
    @Mapping(target = "mimeType", source = "asset.mimeType")
    @Mapping(target = "sizeBytes", source = "asset.sizeBytes")
    @Mapping(target = "expiresAt", source = "expiresAt")
    PresignDownloadResponse toDownloadResponse(MediaAsset asset, String downloadUrl, OffsetDateTime expiresAt);

    default String toMediaRef(UUID mediaId) {
        return MEDIA_URI_PREFIX + mediaId;
    }
}
