package com.petcare.o2o.module.media;

import com.petcare.o2o.common.exception.ApiException;
import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.TooManyRequestsException;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentDto;
import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentInput;
import com.petcare.o2o.module.media.MediaDtos.MediaUploadConfigDto;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadRequest;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadResponse;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

@Service
public class R2StorageService {

    private static final Logger log = LoggerFactory.getLogger(R2StorageService.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final long DEFAULT_MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024;
    private static final long DEFAULT_PRESIGN_EXPIRATION_SECONDS = 300L;
    public static final long USER_MEDIA_MAX_FILE_SIZE_BYTES = 10L * 1024 * 1024; // 10MB

    public static final Set<String> ALLOWED_FOLDERS = Set.of("products", "services");
    public static final Set<String> USER_MEDIA_FOLDERS = Set.of("chat", "reviews");

    public static final Map<String, List<String>> ALLOWED_MIME_EXTENSIONS = Map.of(
        "image/jpeg", List.of("jpg", "jpeg"),
        "image/png", List.of("png"),
        "image/webp", List.of("webp"),
        "image/gif", List.of("gif"),
        "image/avif", List.of("avif")
    );

    public static final Map<String, List<String>> ALLOWED_USER_MEDIA_MIME_EXTENSIONS = Map.ofEntries(
        Map.entry("image/jpeg", List.of("jpg", "jpeg")),
        Map.entry("image/png", List.of("png")),
        Map.entry("image/webp", List.of("webp")),
        Map.entry("image/gif", List.of("gif")),
        Map.entry("image/avif", List.of("avif")),
        Map.entry("video/mp4", List.of("mp4")),
        Map.entry("video/webm", List.of("webm")),
        Map.entry("video/quicktime", List.of("mov"))
    );

    private static final Map<String, String> EXTENSION_TO_MIME = Map.ofEntries(
        Map.entry("jpg", "image/jpeg"),
        Map.entry("jpeg", "image/jpeg"),
        Map.entry("png", "image/png"),
        Map.entry("webp", "image/webp"),
        Map.entry("gif", "image/gif"),
        Map.entry("avif", "image/avif"),
        Map.entry("mp4", "video/mp4"),
        Map.entry("webm", "video/webm"),
        Map.entry("mov", "video/quicktime")
    );

    private static final List<String> ALLOWED_CONTENT_TYPE_LIST = List.of(
        "image/jpeg",
        "image/png",
        "image/webp",
        "image/gif",
        "image/avif"
    );

    private static final List<String> ALLOWED_USER_MEDIA_CONTENT_TYPE_LIST = List.of(
        "image/jpeg",
        "image/png",
        "image/webp",
        "image/gif",
        "image/avif",
        "video/mp4",
        "video/webm",
        "video/quicktime"
    );

    private static final Pattern SAFE_R2_OBJECT_KEY = Pattern.compile(
        "^(products|services)/[a-zA-Z0-9][a-zA-Z0-9/_.-]{1,420}\\.(jpg|jpeg|png|webp|gif|avif)$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SAFE_USER_MEDIA_OBJECT_KEY = Pattern.compile(
        "^(chat|reviews)/[a-zA-Z0-9][a-zA-Z0-9/_.-]{1,420}\\.(jpg|jpeg|png|webp|gif|avif|mp4|webm|mov)$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SAFE_LOCAL_IMAGE_PATH = Pattern.compile(
        "^/images/[a-zA-Z0-9/_.-]{1,300}$"
    );

    private static final Pattern OWNER_SCOPED_USER_MEDIA_KEY = Pattern.compile(
        "^(?:chat|reviews)/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})/.+$"
    );

    private static final int USER_PRESIGN_MAX_PER_WINDOW = 25;
    private static final long USER_PRESIGN_WINDOW_MS = 10L * 60L * 1000L;

    private final AppProperties appProperties;
    private final ConcurrentHashMap<UUID, Deque<Long>> userPresignHistory = new ConcurrentHashMap<>();
    private volatile S3Client s3Client;
    private volatile S3Presigner s3Presigner;

    public R2StorageService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    public boolean isConfigured() {
        return !resolveEndpoint().isBlank()
            && !resolveAccessKeyId().isBlank()
            && !resolveSecretAccessKey().isBlank()
            && !resolveBucketName().isBlank();
    }

    public MediaUploadConfigDto getUploadConfig() {
        return new MediaUploadConfigDto(
            isConfigured(),
            resolveMaxFileSizeBytes(),
            resolvePresignExpirationSeconds(),
            ALLOWED_CONTENT_TYPE_LIST,
            resolvePublicBaseUrl()
        );
    }

    public MediaUploadConfigDto getUserMediaUploadConfig() {
        return new MediaUploadConfigDto(
            isConfigured(),
            USER_MEDIA_MAX_FILE_SIZE_BYTES,
            resolvePresignExpirationSeconds(),
            ALLOWED_USER_MEDIA_CONTENT_TYPE_LIST,
            resolvePublicBaseUrl()
        );
    }

    public String resolvePublicMediaUrl(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return "";
        }
        String trimmed = objectKey.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("/")) {
            return trimmed;
        }
        String publicBase = resolvePublicBaseUrl();
        return publicBase.isBlank() ? trimmed : publicBase + "/" + trimmed;
    }

    public PresignUploadResponse createUserMediaPresignedUpload(PresignUploadRequest req, String actorRole) {
        return createUserMediaPresignedUpload(req, actorRole, null);
    }

    public PresignUploadResponse createUserMediaPresignedUpload(
        PresignUploadRequest req,
        String actorRole,
        UUID ownerUserId
    ) {
        if (req == null) {
            throw new BadRequestException("Thiếu thông tin tệp cần tải lên.");
        }
        if (ownerUserId != null) {
            enforceUserPresignRateLimit(ownerUserId);
        }
        if (!isConfigured()) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Cloudflare R2 chưa được cấu hình trên máy chủ (thiếu R2_ACCOUNT_ID / R2_ACCESS_KEY_ID / R2_SECRET_ACCESS_KEY / R2_BUCKET_NAME)."
            );
        }

        String folder = (req.folder() == null || req.folder().isBlank())
            ? ""
            : req.folder().trim().toLowerCase(Locale.ROOT);
        if (!USER_MEDIA_FOLDERS.contains(folder)) {
            throw new BadRequestException("Thư mục lưu tệp không hợp lệ (chỉ hỗ trợ chat hoặc reviews).");
        }
        String role = actorRole != null ? actorRole.trim().toUpperCase(Locale.ROOT) : "";
        if ("reviews".equals(folder) && !"CUSTOMER".equals(role) && !"ADMIN".equals(role)) {
            throw new ForbiddenException("Chỉ khách hàng mới có thể tải ảnh/video đánh giá.");
        }
        if ("chat".equals(folder) && !Set.of("CUSTOMER", "STAFF", "ADMIN").contains(role)) {
            throw new ForbiddenException("Tài khoản không có quyền tải tệp trong cuộc hội thoại.");
        }

        String mimeType = normalizeMimeType(req.contentType());
        List<String> allowedExts = ALLOWED_USER_MEDIA_MIME_EXTENSIONS.get(mimeType);
        if (allowedExts == null) {
            throw new BadRequestException(
                "Định dạng tệp không được hỗ trợ. Chỉ chấp nhận ảnh (JPG, PNG, WEBP, GIF, AVIF) và video (MP4, WEBM, MOV)."
            );
        }

        if (req.fileSize() == null || req.fileSize() <= 0) {
            throw new BadRequestException("Dung lượng tệp phải lớn hơn 0 byte.");
        }
        if (req.fileSize() > USER_MEDIA_MAX_FILE_SIZE_BYTES) {
            throw new BadRequestException("Dung lượng tệp vượt quá giới hạn tối đa 10MB.");
        }

        if (req.fileName() == null || req.fileName().isBlank()) {
            throw new BadRequestException("Tên tệp không được để trống.");
        }
        String baseName = extractBaseName(req.fileName());
        int lastDot = baseName.lastIndexOf('.');
        if (lastDot <= 0 || lastDot >= baseName.length() - 1) {
            throw new BadRequestException(
                "Tên tệp phải có phần mở rộng hợp lệ (.jpg, .png, .webp, .gif, .avif, .mp4, .webm, .mov)."
            );
        }
        String rawStem = baseName.substring(0, lastDot);
        String ext = baseName.substring(lastDot + 1).toLowerCase(Locale.ROOT);
        if (!allowedExts.contains(ext)) {
            throw new BadRequestException(
                "Phần mở rộng '." + ext + "' không khớp với định dạng MIME '" + mimeType + "'."
            );
        }

        String safeStem = sanitizeStem(rawStem);
        LocalDate today = LocalDate.now(VN_ZONE);
        String shortUuid = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String objectKey = ownerUserId != null
            ? "%s/%s/%04d/%02d/%s-%s.%s".formatted(
                folder,
                ownerUserId,
                today.getYear(),
                today.getMonthValue(),
                shortUuid,
                safeStem,
                ext
            )
            : "%s/%04d/%02d/%s-%s.%s".formatted(
                folder,
                today.getYear(),
                today.getMonthValue(),
                shortUuid,
                safeStem,
                ext
            );

        long expirationSeconds = resolvePresignExpirationSeconds();
        try {
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                .bucket(resolveBucketName())
                .key(objectKey)
                .contentType(mimeType)
                .contentLength(req.fileSize())
                .build();

            PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofSeconds(expirationSeconds))
                .putObjectRequest(putObjectRequest)
                .build();

            PresignedPutObjectRequest presigned = getPresigner().presignPutObject(presignRequest);
            String publicBase = resolvePublicBaseUrl();
            String publicUrl = publicBase.isBlank() ? null : publicBase + "/" + objectKey;

            return new PresignUploadResponse(
                presigned.url().toString(),
                objectKey,
                publicUrl,
                "PUT",
                Map.of("Content-Type", mimeType),
                expirationSeconds
            );
        } catch (SdkException ex) {
            log.error("[R2] Không thể tạo Presigned URL cho key {}: {}", objectKey, ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không thể tạo Presigned URL Cloudflare R2: " + ex.getMessage());
        }
    }

    public List<MediaAttachmentDto> validateAndVerifyUserMediaAttachments(
        List<MediaAttachmentInput> inputs,
        String expectedFolder,
        int maxCount
    ) {
        return validateAndVerifyUserMediaAttachments(inputs, expectedFolder, maxCount, null);
    }

    public List<MediaAttachmentDto> validateAndVerifyUserMediaAttachments(
        List<MediaAttachmentInput> inputs,
        String expectedFolder,
        int maxCount,
        UUID expectedOwnerUserId
    ) {
        if (inputs == null || inputs.isEmpty()) {
            return List.of();
        }
        if (inputs.size() > maxCount) {
            throw new BadRequestException("Chỉ được đính kèm tối đa " + maxCount + " ảnh/video.");
        }

        String publicBase = resolvePublicBaseUrl();
        Set<String> seenKeys = new LinkedHashSet<>();
        List<MediaAttachmentDto> verified = new ArrayList<>();

        for (MediaAttachmentInput input : inputs) {
            if (input == null) {
                throw new BadRequestException("Thông tin tệp đính kèm không hợp lệ.");
            }
            String candidate = (input.objectKey() != null && !input.objectKey().isBlank())
                ? input.objectKey().trim()
                : (input.url() != null ? input.url().trim() : "");
            if (candidate.isBlank() || candidate.length() > 500) {
                throw new BadRequestException("Object Key tệp đính kèm không hợp lệ.");
            }
            String lower = candidate.toLowerCase(Locale.ROOT);
            if (lower.startsWith("javascript:")
                || lower.startsWith("vbscript:")
                || lower.startsWith("data:")
                || lower.startsWith("blob:")
                || lower.startsWith("file:")
                || candidate.contains("..")
                || candidate.chars().anyMatch(ch -> ch < 32 || ch == 127)) {
                throw new BadRequestException("Đường dẫn tệp đính kèm không hợp lệ.");
            }
            if (!publicBase.isBlank() && lower.startsWith(publicBase.toLowerCase(Locale.ROOT) + "/")) {
                candidate = candidate.substring(publicBase.length() + 1);
            }
            if (!isUserMediaObjectKey(candidate)) {
                throw new BadRequestException(
                    "Object Key tệp đính kèm không hợp lệ (chỉ chấp nhận ảnh JPG/PNG/WEBP/GIF/AVIF hoặc video MP4/WEBM/MOV)."
                );
            }
            if (!candidate.startsWith(expectedFolder + "/")) {
                throw new BadRequestException("Object Key tệp phải nằm trong thư mục '" + expectedFolder + "/'.");
            }
            if (expectedOwnerUserId != null) {
                Matcher ownerMatcher = OWNER_SCOPED_USER_MEDIA_KEY.matcher(candidate);
                if (ownerMatcher.matches() && !expectedOwnerUserId.toString().equalsIgnoreCase(ownerMatcher.group(1))) {
                    throw new ForbiddenException("Bạn không có quyền sử dụng tệp đính kèm thuộc tài khoản khác.");
                }
            }
            if (input.fileSize() != null && (input.fileSize() <= 0 || input.fileSize() > USER_MEDIA_MAX_FILE_SIZE_BYTES)) {
                throw new BadRequestException("Dung lượng mỗi ảnh/video tối đa 10MB.");
            }
            if (!seenKeys.add(candidate)) {
                continue;
            }

            String ext = candidate.substring(candidate.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            String inferredMime = EXTENSION_TO_MIME.getOrDefault(ext, "application/octet-stream");
            String declaredMime = normalizeMimeType(input.contentType());
            if (!declaredMime.isBlank()) {
                List<String> extsForMime = ALLOWED_USER_MEDIA_MIME_EXTENSIONS.get(declaredMime);
                if (extsForMime == null || !extsForMime.contains(ext)) {
                    throw new BadRequestException("Định dạng tệp không khớp với phần mở rộng '." + ext + "'.");
                }
            }

            VerifiedR2Metadata meta = verifyUserMediaObjectOnR2(candidate);
            String finalMime = meta != null ? meta.contentType() : (!declaredMime.isBlank() ? declaredMime : inferredMime);
            Long finalSize = meta != null ? meta.contentLength() : input.fileSize();
            String mediaType = finalMime.startsWith("video/") ? "VIDEO" : "IMAGE";
            String safeFileName = sanitizeDisplayFileName(input.fileName(), candidate);

            verified.add(new MediaAttachmentDto(
                candidate,
                resolvePublicMediaUrl(candidate),
                mediaType,
                finalMime,
                safeFileName,
                finalSize
            ));
        }

        return verified;
    }

    private record VerifiedR2Metadata(String contentType, long contentLength) {}

    private VerifiedR2Metadata verifyUserMediaObjectOnR2(String objectKey) {
        if (!isConfigured()) {
            log.info("[R2] R2 chưa cấu hình — bỏ qua bước HeadObject kiểm tra tồn tại cho key {}", objectKey);
            return null;
        }

        try {
            HeadObjectResponse head = getS3Client().headObject(
                HeadObjectRequest.builder()
                    .bucket(resolveBucketName())
                    .key(objectKey)
                    .build()
            );

            Long contentLength = head.contentLength();
            if (contentLength == null || contentLength <= 0 || contentLength > USER_MEDIA_MAX_FILE_SIZE_BYTES) {
                deleteObjectQuietly(objectKey);
                throw new BadRequestException("Tệp trên Cloudflare R2 có dung lượng không hợp lệ (tối đa 10MB).");
            }

            String uploadedMime = normalizeMimeType(head.contentType());
            if (!ALLOWED_USER_MEDIA_MIME_EXTENSIONS.containsKey(uploadedMime)) {
                deleteObjectQuietly(objectKey);
                throw new BadRequestException(
                    "Tệp đã tải lên R2 không phải ảnh hoặc video hợp lệ (Content-Type: " + head.contentType() + ")."
                );
            }
            return new VerifiedR2Metadata(uploadedMime, contentLength);
        } catch (NoSuchKeyException ex) {
            throw new BadRequestException(
                "Tệp chưa được tải lên Cloudflare R2 (không tìm thấy Object Key: " + objectKey + ")."
            );
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BadRequestException(
                    "Tệp chưa được tải lên Cloudflare R2 (không tìm thấy Object Key: " + objectKey + ")."
                );
            }
            log.warn("[R2] Lỗi HeadObject cho key {} (HTTP {}): {}", objectKey, ex.statusCode(), ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không thể xác minh tệp trên Cloudflare R2.");
        } catch (SdkException ex) {
            log.warn("[R2] Lỗi kết nối khi xác minh key {}: {}", objectKey, ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không thể kết nối Cloudflare R2 để xác minh tệp.");
        }
    }

    private String sanitizeDisplayFileName(String rawFileName, String objectKey) {
        String source = (rawFileName != null && !rawFileName.isBlank()) ? rawFileName : objectKey;
        String base = extractBaseName(source).replaceAll("[\\p{Cntrl}]", "").trim();
        if (base.isBlank()) {
            base = extractBaseName(objectKey);
        }
        return base.length() > 160 ? base.substring(0, 160) : base;
    }

    public PresignUploadResponse createPresignedUpload(PresignUploadRequest req) {
        if (req == null) {
            throw new BadRequestException("Thiếu thông tin ảnh cần tải lên.");
        }
        if (!isConfigured()) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Cloudflare R2 chưa được cấu hình trên máy chủ (thiếu R2_ACCOUNT_ID / R2_ACCESS_KEY_ID / R2_SECRET_ACCESS_KEY / R2_BUCKET_NAME)."
            );
        }

        String folder = (req.folder() == null || req.folder().isBlank())
            ? "products"
            : req.folder().trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_FOLDERS.contains(folder)) {
            throw new BadRequestException("Thư mục lưu ảnh không hợp lệ (chỉ hỗ trợ products hoặc services).");
        }

        String mimeType = normalizeMimeType(req.contentType());
        List<String> allowedExts = ALLOWED_MIME_EXTENSIONS.get(mimeType);
        if (allowedExts == null) {
            throw new BadRequestException("Định dạng ảnh không được hỗ trợ. Chỉ chấp nhận JPG, PNG, WEBP, GIF, AVIF.");
        }

        long maxBytes = resolveMaxFileSizeBytes();
        if (req.fileSize() == null || req.fileSize() <= 0) {
            throw new BadRequestException("Dung lượng file ảnh phải lớn hơn 0 byte.");
        }
        if (req.fileSize() > maxBytes) {
            long maxMb = Math.max(1L, maxBytes / (1024L * 1024L));
            throw new BadRequestException("Dung lượng ảnh vượt quá giới hạn tối đa " + maxMb + "MB.");
        }

        if (req.fileName() == null || req.fileName().isBlank()) {
            throw new BadRequestException("Tên file ảnh không được để trống.");
        }
        String baseName = extractBaseName(req.fileName());
        int lastDot = baseName.lastIndexOf('.');
        if (lastDot <= 0 || lastDot >= baseName.length() - 1) {
            throw new BadRequestException("Tên file ảnh phải có phần mở rộng hợp lệ (.jpg, .png, .webp, .gif, .avif).");
        }
        String rawStem = baseName.substring(0, lastDot);
        String ext = baseName.substring(lastDot + 1).toLowerCase(Locale.ROOT);
        if (!allowedExts.contains(ext)) {
            throw new BadRequestException(
                "Phần mở rộng '." + ext + "' không khớp với định dạng MIME '" + mimeType + "'."
            );
        }

        String safeStem = sanitizeStem(rawStem);
        LocalDate today = LocalDate.now(VN_ZONE);
        String shortUuid = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String objectKey = "%s/%04d/%02d/%s-%s.%s".formatted(
            folder,
            today.getYear(),
            today.getMonthValue(),
            shortUuid,
            safeStem,
            ext
        );

        long expirationSeconds = resolvePresignExpirationSeconds();
        try {
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                .bucket(resolveBucketName())
                .key(objectKey)
                .contentType(mimeType)
                .contentLength(req.fileSize())
                .build();

            PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofSeconds(expirationSeconds))
                .putObjectRequest(putObjectRequest)
                .build();

            PresignedPutObjectRequest presigned = getPresigner().presignPutObject(presignRequest);
            String publicBase = resolvePublicBaseUrl();
            String publicUrl = publicBase.isBlank() ? null : publicBase + "/" + objectKey;

            return new PresignUploadResponse(
                presigned.url().toString(),
                objectKey,
                publicUrl,
                "PUT",
                Map.of("Content-Type", mimeType),
                expirationSeconds
            );
        } catch (SdkException ex) {
            log.error("[R2] Không thể tạo Presigned URL cho key {}: {}", objectKey, ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không thể tạo Presigned URL Cloudflare R2: " + ex.getMessage());
        }
    }

    public void deleteObjectAfterCommitQuietly(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteObjectQuietly(objectKey);
                }
            });
        } else {
            deleteObjectQuietly(objectKey);
        }
    }

    private void enforceUserPresignRateLimit(UUID userId) {
        long now = System.currentTimeMillis();
        long cutoff = now - USER_PRESIGN_WINDOW_MS;
        Deque<Long> deque = userPresignHistory.computeIfAbsent(userId, ignored -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
                deque.pollFirst();
            }
            if (deque.size() >= USER_PRESIGN_MAX_PER_WINDOW) {
                throw new TooManyRequestsException(
                    "Bạn đã yêu cầu tải tệp quá nhiều lần trong 10 phút qua. Vui lòng thử lại sau ít phút."
                );
            }
            deque.addLast(now);
        }
    }

    /**
     * Validate and optionally verify an image reference (R2 Object Key, legacy /images/... path, or external HTTPS URL)
     * before storing it in PostgreSQL.
     */
    public String validateAndVerifyImageReference(
        String imageObjectKey,
        String imageUrl,
        String expectedFolder,
        String defaultFallback
    ) {
        String candidate = (imageObjectKey != null && !imageObjectKey.isBlank())
            ? imageObjectKey.trim()
            : (imageUrl != null ? imageUrl.trim() : "");

        if (candidate.isBlank()) {
            return defaultFallback;
        }
        if (candidate.length() > 500) {
            throw new BadRequestException("Đường dẫn hoặc Object Key ảnh quá dài (tối đa 500 ký tự).");
        }

        String lower = candidate.toLowerCase(Locale.ROOT);
        if (lower.startsWith("javascript:")
            || lower.startsWith("vbscript:")
            || lower.startsWith("data:")
            || lower.startsWith("blob:")
            || lower.startsWith("file:")) {
            throw new BadRequestException("Đường dẫn ảnh không hợp lệ.");
        }
        if (candidate.contains("..") || candidate.chars().anyMatch(ch -> ch < 32 || ch == 127)) {
            throw new BadRequestException("Đường dẫn hoặc Object Key ảnh chứa ký tự không hợp lệ.");
        }

        // If admin pasted a full URL belonging to our configured R2 Public Domain, normalize it back to the pure Object Key
        String publicBase = resolvePublicBaseUrl();
        if (!publicBase.isBlank() && lower.startsWith(publicBase.toLowerCase(Locale.ROOT) + "/")) {
            String stripped = candidate.substring(publicBase.length() + 1);
            if (isR2ObjectKey(stripped)) {
                candidate = stripped;
                lower = candidate.toLowerCase(Locale.ROOT);
            }
        }

        // Legacy static local studio asset (/images/*.webp)
        if (candidate.startsWith("/images/")) {
            if (!SAFE_LOCAL_IMAGE_PATH.matcher(candidate).matches()) {
                throw new BadRequestException("Đường dẫn ảnh nội bộ không hợp lệ.");
            }
            return candidate;
        }

        // External HTTPS/HTTP URL (legacy compatibility)
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            try {
                URI uri = URI.create(candidate);
                if (uri.getHost() == null || uri.getHost().isBlank()) {
                    throw new BadRequestException("URL ảnh không hợp lệ.");
                }
            } catch (IllegalArgumentException ex) {
                throw new BadRequestException("URL ảnh không đúng định dạng.");
            }
            return candidate;
        }

        // Otherwise treat strictly as a Cloudflare R2 Object Key
        if (!isR2ObjectKey(candidate)) {
            throw new BadRequestException(
                "Object Key ảnh không hợp lệ (định dạng chuẩn: products/... hoặc services/... với đuôi ảnh hợp lệ)."
            );
        }
        if (expectedFolder != null && !expectedFolder.isBlank() && !candidate.startsWith(expectedFolder + "/")) {
            throw new BadRequestException("Object Key ảnh phải nằm trong thư mục '" + expectedFolder + "/'.");
        }

        verifyObjectExistsOnR2(candidate);
        return candidate;
    }

    public void verifyObjectExistsOnR2(String objectKey) {
        if (!isConfigured()) {
            log.info("[R2] R2 chưa cấu hình — bỏ qua bước HeadObject kiểm tra tồn tại cho key {}", objectKey);
            return;
        }

        try {
            HeadObjectResponse head = getS3Client().headObject(
                HeadObjectRequest.builder()
                    .bucket(resolveBucketName())
                    .key(objectKey)
                    .build()
            );

            Long contentLength = head.contentLength();
            long maxBytes = resolveMaxFileSizeBytes();
            if (contentLength == null || contentLength <= 0 || contentLength > maxBytes) {
                deleteObjectQuietly(objectKey);
                long maxMb = Math.max(1L, maxBytes / (1024L * 1024L));
                throw new BadRequestException(
                    "File ảnh trên Cloudflare R2 có dung lượng không hợp lệ (tối đa " + maxMb + "MB)."
                );
            }

            String uploadedMime = normalizeMimeType(head.contentType());
            if (!ALLOWED_MIME_EXTENSIONS.containsKey(uploadedMime)) {
                deleteObjectQuietly(objectKey);
                throw new BadRequestException(
                    "File đã tải lên R2 không có định dạng ảnh hợp lệ (Content-Type: " + head.contentType() + ")."
                );
            }
        } catch (NoSuchKeyException ex) {
            throw new BadRequestException(
                "Ảnh chưa được tải lên Cloudflare R2 (không tìm thấy Object Key: " + objectKey + ")."
            );
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new BadRequestException(
                    "Ảnh chưa được tải lên Cloudflare R2 (không tìm thấy Object Key: " + objectKey + ")."
                );
            }
            log.warn("[R2] Lỗi HeadObject cho key {} (HTTP {}): {}", objectKey, ex.statusCode(), ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không thể xác minh ảnh trên Cloudflare R2.");
        } catch (SdkException ex) {
            log.warn("[R2] Lỗi kết nối khi xác minh key {}: {}", objectKey, ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không thể kết nối Cloudflare R2 để xác minh ảnh.");
        }
    }

    public void deleteObjectQuietly(String objectKey) {
        if (!isConfigured() || (!isR2ObjectKey(objectKey) && !isUserMediaObjectKey(objectKey))) {
            return;
        }
        try {
            getS3Client().deleteObject(
                DeleteObjectRequest.builder()
                    .bucket(resolveBucketName())
                    .key(objectKey)
                    .build()
            );
            log.info("[R2] Đã dọn tệp cũ trên R2: {}", objectKey);
        } catch (Exception ex) {
            log.warn("[R2] Không thể xóa tệp cũ {} trên R2: {}", objectKey, ex.getMessage());
        }
    }

    public static boolean isR2ObjectKey(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("/")
            || trimmed.startsWith("http://")
            || trimmed.startsWith("https://")
            || trimmed.contains("..")
            || trimmed.contains("//")) {
            return false;
        }
        return SAFE_R2_OBJECT_KEY.matcher(trimmed).matches();
    }

    public static boolean isUserMediaObjectKey(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("/")
            || trimmed.startsWith("http://")
            || trimmed.startsWith("https://")
            || trimmed.contains("..")
            || trimmed.contains("//")) {
            return false;
        }
        return SAFE_USER_MEDIA_OBJECT_KEY.matcher(trimmed).matches();
    }

    public static String extractObjectKey(String storedImageUrl) {
        if (isR2ObjectKey(storedImageUrl)) {
            return storedImageUrl.trim();
        }
        return null;
    }

    private S3Client getS3Client() {
        S3Client client = this.s3Client;
        if (client == null) {
            synchronized (this) {
                client = this.s3Client;
                if (client == null) {
                    client = S3Client.builder()
                        .endpointOverride(URI.create(resolveEndpoint()))
                        .region(Region.of("auto"))
                        .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(resolveAccessKeyId(), resolveSecretAccessKey())
                        ))
                        .serviceConfiguration(S3Configuration.builder()
                            .pathStyleAccessEnabled(true)
                            .chunkedEncodingEnabled(false)
                            .build())
                        .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                        .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                        .build();
                    this.s3Client = client;
                }
            }
        }
        return client;
    }

    private S3Presigner getPresigner() {
        S3Presigner presigner = this.s3Presigner;
        if (presigner == null) {
            synchronized (this) {
                presigner = this.s3Presigner;
                if (presigner == null) {
                    presigner = S3Presigner.builder()
                        .endpointOverride(URI.create(resolveEndpoint()))
                        .region(Region.of("auto"))
                        .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create(resolveAccessKeyId(), resolveSecretAccessKey())
                        ))
                        .serviceConfiguration(S3Configuration.builder()
                            .pathStyleAccessEnabled(true)
                            .chunkedEncodingEnabled(false)
                            .build())
                        .build();
                    this.s3Presigner = presigner;
                }
            }
        }
        return presigner;
    }

    @PreDestroy
    public void close() {
        if (s3Presigner != null) {
            s3Presigner.close();
        }
        if (s3Client != null) {
            s3Client.close();
        }
    }

    private String resolveEndpoint() {
        AppProperties.R2 r2 = appProperties.r2();
        if (r2 == null) return "";
        if (r2.endpoint() != null && !r2.endpoint().isBlank()) {
            return r2.endpoint().trim().replaceAll("/+$", "");
        }
        if (r2.accountId() != null && !r2.accountId().isBlank()) {
            return "https://" + r2.accountId().trim() + ".r2.cloudflarestorage.com";
        }
        return "";
    }

    private String resolveAccessKeyId() {
        AppProperties.R2 r2 = appProperties.r2();
        return r2 != null && r2.accessKeyId() != null ? r2.accessKeyId().trim() : "";
    }

    private String resolveSecretAccessKey() {
        AppProperties.R2 r2 = appProperties.r2();
        return r2 != null && r2.secretAccessKey() != null ? r2.secretAccessKey().trim() : "";
    }

    private String resolveBucketName() {
        AppProperties.R2 r2 = appProperties.r2();
        return r2 != null && r2.bucketName() != null ? r2.bucketName().trim() : "";
    }

    private String resolvePublicBaseUrl() {
        AppProperties.R2 r2 = appProperties.r2();
        if (r2 == null || r2.publicBaseUrl() == null || r2.publicBaseUrl().isBlank()) {
            return "";
        }
        return r2.publicBaseUrl().trim().replaceAll("/+$", "");
    }

    private long resolvePresignExpirationSeconds() {
        AppProperties.R2 r2 = appProperties.r2();
        long configured = r2 != null ? r2.presignExpirationSeconds() : 0L;
        return configured >= 30 && configured <= 3600 ? configured : DEFAULT_PRESIGN_EXPIRATION_SECONDS;
    }

    private long resolveMaxFileSizeBytes() {
        AppProperties.R2 r2 = appProperties.r2();
        long configured = r2 != null ? r2.maxFileSizeBytes() : 0L;
        return configured > 0 ? configured : DEFAULT_MAX_FILE_SIZE_BYTES;
    }

    private String normalizeMimeType(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        int semi = trimmed.indexOf(';');
        return semi >= 0 ? trimmed.substring(0, semi).trim() : trimmed;
    }

    private String extractBaseName(String rawFileName) {
        String normalized = rawFileName.trim().replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        return slash >= 0 ? normalized.substring(slash + 1) : normalized;
    }

    private String sanitizeStem(String rawStem) {
        String normalized = Normalizer.normalize(rawStem == null ? "image" : rawStem, Normalizer.Form.NFD)
            .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
        if (normalized.isBlank()) {
            return "image";
        }
        return normalized.length() > 48 ? normalized.substring(0, 48).replaceAll("-$", "") : normalized;
    }
}
