package com.example.personal_management_app.media.core.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.media.core.dtos.BatchPresignDownloadRequest;
import com.example.personal_management_app.media.core.dtos.BatchPresignDownloadResponse;
import com.example.personal_management_app.media.core.dtos.ConfirmMediaResponse;
import com.example.personal_management_app.media.core.dtos.PresignDownloadResponse;
import com.example.personal_management_app.media.core.dtos.PresignUploadRequest;
import com.example.personal_management_app.media.core.dtos.PresignUploadResponse;
import com.example.personal_management_app.media.core.enums.MediaScope;
import com.example.personal_management_app.media.core.enums.MediaStatus;
import com.example.personal_management_app.media.core.exception.MediaAccessDeniedException;
import com.example.personal_management_app.media.core.exception.MediaNotFoundException;
import com.example.personal_management_app.media.core.exception.MediaNotReadyException;
import com.example.personal_management_app.media.core.exception.MediaValidationException;
import com.example.personal_management_app.media.core.infrastructure.config.R2StorageProperties;
import com.example.personal_management_app.media.core.infrastructure.mapstruct.MediaMapper;
import com.example.personal_management_app.media.core.infrastructure.persistence.entities.MediaAsset;
import com.example.personal_management_app.media.core.infrastructure.persistence.repositories.MediaAssetRepository;
import com.example.personal_management_app.note.collaboration.enums.NoteAccessRole;
import com.example.personal_management_app.note.core.exception.NoteNotFoundException;
import com.example.personal_management_app.note.core.service.NoteService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaService {

    public static final String MEDIA_URI_PREFIX = MediaMapper.MEDIA_URI_PREFIX;

    private static final long MAX_AVATAR_BYTES = 5L * 1024 * 1024;
    private static final long MAX_NOTE_IMAGE_BYTES = 15L * 1024 * 1024;
    private static final long MAX_NOTE_AUDIO_BYTES = 25L * 1024 * 1024;

    private static final Map<String, String> AVATAR_MIME_TO_EXT = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp"
    );

    private static final Map<String, String> NOTE_IMAGE_MIME_TO_EXT = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp",
            "image/heic", "heic"
    );

    private static final Map<String, String> NOTE_AUDIO_MIME_TO_EXT = Map.of(
            "audio/mp4", "m4a",
            "audio/mpeg", "mp3",
            "audio/ogg", "ogg",
            "audio/wav", "wav",
            "audio/webm", "webm"
    );

    private final MediaAssetRepository mediaAssetRepository;
    private final MediaStorageClient storageClient;
    private final R2StorageProperties storageProperties;
    private final CurrentUserProvider currentUserProvider;
    private final NoteService noteService;
    private final MediaMapper mediaMapper;

    public PresignUploadResponse presignUpload(PresignUploadRequest request) {
        UUID actorId = requireAuthenticatedUser();
        MediaScope scope = request.scope();
        String normalizedMime = normalizeMimeType(request.mimeType());
        long sizeBytes = request.sizeBytes();

        String extension = validateMimeAndSize(scope, normalizedMime, sizeBytes);
        UUID noteId = validateScopeAndNoteWriteAccess(scope, request.noteId());

        UUID mediaId = request.id() != null ? request.id() : UUID.randomUUID();
        Optional<MediaAsset> existingOpt = mediaAssetRepository.findById(mediaId);
        MediaAsset asset;
        if (existingOpt.isPresent()) {
            MediaAsset existing = existingOpt.get();
            if (!actorId.equals(existing.getOwnerId())) {
                throw new MediaAccessDeniedException("Media ID is already owned by another user");
            }
            if (existing.getStatus() == MediaStatus.DELETED) {
                throw new MediaValidationException("Cannot re-upload a deleted media asset");
            }
            if (existing.getStatus() == MediaStatus.READY) {
                throw new MediaValidationException("Media asset is already uploaded and confirmed");
            }
            if (existing.getScope() != scope || !Objects.equals(existing.getNoteId(), noteId)) {
                throw new MediaValidationException("Media ID metadata does not match the existing pending upload");
            }
            existing.setMimeType(normalizedMime);
            existing.setSizeBytes(sizeBytes);
            asset = mediaAssetRepository.save(existing);
        } else {
            String objectKey = buildObjectKey(scope, actorId, noteId, mediaId, extension);
            asset = mediaAssetRepository.save(MediaAsset.builder()
                    .id(mediaId)
                    .ownerId(actorId)
                    .noteId(noteId)
                    .scope(scope)
                    .objectKey(objectKey)
                    .mimeType(normalizedMime)
                    .sizeBytes(sizeBytes)
                    .status(MediaStatus.PENDING)
                    .build());
        }

        MediaStorageClient.PresignedUpload presigned = storageClient.presignPut(
                asset.getObjectKey(),
                asset.getMimeType(),
                asset.getSizeBytes(),
                storageProperties.putTtl()
        );

        return new PresignUploadResponse(
                asset.getId(),
                mediaMapper.toMediaRef(asset.getId()),
                presigned.uploadUrl(),
                presigned.requiredHeaders(),
                presigned.expiresAt()
        );
    }

    public ConfirmMediaResponse confirmUpload(UUID mediaId) {
        UUID actorId = requireAuthenticatedUser();
        MediaAsset asset = mediaAssetRepository.findById(mediaId)
                .orElseThrow(() -> new MediaNotFoundException(mediaId.toString()));

        if (!actorId.equals(asset.getOwnerId())) {
            throw new MediaAccessDeniedException("Only the uploader can confirm this media asset");
        }
        if (asset.getStatus() == MediaStatus.DELETED) {
            throw new MediaNotFoundException(mediaId.toString());
        }
        if (asset.getStatus() == MediaStatus.READY) {
            return mediaMapper.toConfirmResponse(asset);
        }

        MediaStorageClient.StoredObjectMetadata metadata = storageClient.headObject(asset.getObjectKey())
                .orElseThrow(() -> new MediaValidationException("Uploaded object was not found in cloud storage"));

        long maxAllowed = maxSizeForScope(asset.getScope());
        if (metadata.sizeBytes() <= 0 || metadata.sizeBytes() > maxAllowed) {
            throw new MediaValidationException("Uploaded object size exceeds the allowed limit");
        }

        asset.setSizeBytes(metadata.sizeBytes());
        asset.setEtag(metadata.etag());
        asset.setStatus(MediaStatus.READY);
        MediaAsset saved = mediaAssetRepository.save(asset);
        return mediaMapper.toConfirmResponse(saved);
    }

    public PresignDownloadResponse presignDownload(UUID mediaId) {
        requireAuthenticatedUser();
        MediaAsset asset = mediaAssetRepository.findById(mediaId)
                .orElseThrow(() -> new MediaNotFoundException(mediaId.toString()));

        if (asset.getStatus() == MediaStatus.DELETED) {
            throw new MediaNotFoundException(mediaId.toString());
        }
        authorizeRead(asset);
        if (asset.getStatus() == MediaStatus.PENDING) {
            throw new MediaNotReadyException(mediaId.toString());
        }

        MediaStorageClient.PresignedDownload presigned = storageClient.presignGet(
                asset.getObjectKey(),
                storageProperties.getTtl()
        );
        return mediaMapper.toDownloadResponse(asset, presigned.downloadUrl(), presigned.expiresAt());
    }

    public BatchPresignDownloadResponse presignDownloads(BatchPresignDownloadRequest request) {
        requireAuthenticatedUser();
        Set<UUID> uniqueIds = new LinkedHashSet<>(request.mediaIds());
        Map<UUID, MediaAsset> byId = new LinkedHashMap<>();
        for (MediaAsset asset : mediaAssetRepository.findAllById(uniqueIds)) {
            byId.put(asset.getId(), asset);
        }

        List<PresignDownloadResponse> items = new ArrayList<>();
        List<UUID> pendingIds = new ArrayList<>();
        List<UUID> unavailableIds = new ArrayList<>();

        for (UUID mediaId : uniqueIds) {
            MediaAsset asset = byId.get(mediaId);
            if (asset == null || asset.getStatus() == MediaStatus.DELETED || !canRead(asset)) {
                unavailableIds.add(mediaId);
                continue;
            }
            if (asset.getStatus() == MediaStatus.PENDING) {
                pendingIds.add(mediaId);
                continue;
            }
            MediaStorageClient.PresignedDownload presigned = storageClient.presignGet(
                    asset.getObjectKey(),
                    storageProperties.getTtl()
            );
            items.add(mediaMapper.toDownloadResponse(asset, presigned.downloadUrl(), presigned.expiresAt()));
        }

        return new BatchPresignDownloadResponse(items, pendingIds, unavailableIds);
    }

    public void deleteMedia(UUID mediaId) {
        UUID actorId = requireAuthenticatedUser();
        MediaAsset asset = mediaAssetRepository.findById(mediaId)
                .orElseThrow(() -> new MediaNotFoundException(mediaId.toString()));

        boolean isUploader = actorId.equals(asset.getOwnerId());
        boolean isNoteOwner = asset.getNoteId() != null && noteService.isOwner(asset.getNoteId());
        if (!isUploader && !isNoteOwner) {
            throw new MediaAccessDeniedException("You do not have permission to delete this media asset");
        }

        if (asset.getStatus() != MediaStatus.DELETED) {
            asset.setStatus(MediaStatus.DELETED);
            asset.setDeletedAt(OffsetDateTime.now());
            mediaAssetRepository.save(asset);
        }

        if (storageClient.isEnabled()) {
            try {
                storageClient.deleteObject(asset.getObjectKey());
            } catch (RuntimeException ex) {
                log.warn("Immediate R2 delete failed for media {} (will be retried by cleanup job): {}",
                        mediaId, ex.getMessage());
            }
        }
    }

    @Transactional(readOnly = true)
    public void requireReadyAvatarOwnedBy(UUID mediaId, UUID ownerId) {
        MediaAsset asset = mediaAssetRepository.findById(mediaId)
                .orElseThrow(() -> new MediaNotFoundException(mediaId.toString()));
        if (asset.getScope() != MediaScope.AVATAR) {
            throw new MediaValidationException("Media asset is not an avatar");
        }
        if (!ownerId.equals(asset.getOwnerId())) {
            throw new MediaAccessDeniedException("Avatar media asset belongs to another user");
        }
        if (asset.getStatus() != MediaStatus.READY) {
            throw new MediaNotReadyException(mediaId.toString());
        }
    }

    @Transactional
    public void markAvatarDeletedIfOwned(UUID mediaId, UUID ownerId) {
        mediaAssetRepository.findById(mediaId).ifPresent(asset -> {
            if (asset.getScope() == MediaScope.AVATAR
                    && ownerId.equals(asset.getOwnerId())
                    && asset.getStatus() != MediaStatus.DELETED) {
                asset.setStatus(MediaStatus.DELETED);
                asset.setDeletedAt(OffsetDateTime.now());
                mediaAssetRepository.save(asset);
            }
        });
    }

    public Optional<UUID> parseMediaRef(String ref) {
        if (ref == null || !ref.startsWith(MEDIA_URI_PREFIX)) {
            return Optional.empty();
        }
        String rawId = ref.substring(MEDIA_URI_PREFIX.length()).trim();
        if (rawId.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(rawId));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private UUID requireAuthenticatedUser() {
        return currentUserProvider.getCurrentUserId()
                .orElseThrow(() -> new MediaAccessDeniedException("Authentication is required"));
    }

    private UUID validateScopeAndNoteWriteAccess(MediaScope scope, UUID noteId) {
        if (!scope.isNoteScoped()) {
            if (noteId != null) {
                throw new MediaValidationException("noteId must not be provided for AVATAR uploads");
            }
            return null;
        }
        if (noteId == null) {
            throw new MediaValidationException("noteId is required for " + scope + " uploads");
        }
        try {
            NoteAccessRole role = noteService.resolveActiveAccessRole(noteId);
            if (role == NoteAccessRole.VIEWER) {
                throw new MediaAccessDeniedException("Viewers cannot upload media to this note");
            }
        } catch (NoteNotFoundException ex) {
            throw new MediaAccessDeniedException("Note not found or not accessible for media upload");
        }
        return noteId;
    }

    private void authorizeRead(MediaAsset asset) {
        if (!canRead(asset)) {
            throw new MediaAccessDeniedException("You do not have access to this media asset");
        }
    }

    private boolean canRead(MediaAsset asset) {
        if (asset.getScope() == MediaScope.AVATAR) {
            return true;
        }
        if (asset.getNoteId() == null) {
            return false;
        }
        try {
            noteService.requireVisible(asset.getNoteId());
            return true;
        } catch (NoteNotFoundException ex) {
            return false;
        }
    }

    private String normalizeMimeType(String mimeType) {
        if (mimeType == null || mimeType.isBlank()) {
            throw new MediaValidationException("mimeType must not be blank");
        }
        return mimeType.trim().toLowerCase(Locale.ROOT);
    }

    private String validateMimeAndSize(MediaScope scope, String mimeType, long sizeBytes) {
        Map<String, String> allowed = switch (scope) {
            case AVATAR -> AVATAR_MIME_TO_EXT;
            case NOTE_IMAGE, NOTE_THEME -> NOTE_IMAGE_MIME_TO_EXT;
            case NOTE_AUDIO -> NOTE_AUDIO_MIME_TO_EXT;
        };
        String ext = allowed.get(mimeType);
        if (ext == null) {
            throw new MediaValidationException("Unsupported mimeType '" + mimeType + "' for scope " + scope);
        }
        long maxBytes = maxSizeForScope(scope);
        if (sizeBytes <= 0 || sizeBytes > maxBytes) {
            throw new MediaValidationException(
                    "File size must be between 1 and " + maxBytes + " bytes for scope " + scope);
        }
        return ext;
    }

    private long maxSizeForScope(MediaScope scope) {
        return switch (scope) {
            case AVATAR -> MAX_AVATAR_BYTES;
            case NOTE_IMAGE, NOTE_THEME -> MAX_NOTE_IMAGE_BYTES;
            case NOTE_AUDIO -> MAX_NOTE_AUDIO_BYTES;
        };
    }

    private String buildObjectKey(MediaScope scope, UUID ownerId, UUID noteId, UUID mediaId, String ext) {
        return switch (scope) {
            case AVATAR -> "avatars/" + ownerId + "/" + mediaId + "." + ext;
            case NOTE_IMAGE -> "notes/" + noteId + "/images/" + mediaId + "." + ext;
            case NOTE_THEME -> "notes/" + noteId + "/themes/" + mediaId + "." + ext;
            case NOTE_AUDIO -> "notes/" + noteId + "/audio/" + mediaId + "." + ext;
        };
    }
}
