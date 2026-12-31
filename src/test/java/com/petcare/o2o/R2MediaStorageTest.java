package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.petcare.o2o.common.exception.ApiException;
import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentDto;
import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentInput;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadRequest;
import com.petcare.o2o.module.media.MediaDtos.PresignUploadResponse;
import com.petcare.o2o.module.media.R2StorageService;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class R2MediaStorageTest {

    private record StoredObject(String contentType, long contentLength, byte[] bytes) {}

    private HttpServer mockR2Server;
    private String mockEndpoint;
    private final Map<String, StoredObject> bucketObjects = new ConcurrentHashMap<>();
    private final List<String> deletedKeys = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startMockR2Server() throws Exception {
        bucketObjects.clear();
        deletedKeys.clear();
        mockR2Server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockR2Server.createContext("/petcare-images/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String key = path.substring("/petcare-images/".length());
            String method = exchange.getRequestMethod();

            if ("PUT".equalsIgnoreCase(method)) {
                byte[] body = exchange.getRequestBody().readAllBytes();
                String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                bucketObjects.put(key, new StoredObject(contentType, body.length, body));
                exchange.getResponseHeaders().set("ETag", "\"mock-etag-123\"");
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }

            if ("HEAD".equalsIgnoreCase(method)) {
                StoredObject obj = bucketObjects.get(key);
                if (obj == null) {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                if (obj.contentType() != null) {
                    exchange.getResponseHeaders().set("Content-Type", obj.contentType());
                }
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(obj.contentLength()));
                exchange.getResponseHeaders().set("ETag", "\"mock-etag-123\"");
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }

            if ("DELETE".equalsIgnoreCase(method)) {
                bucketObjects.remove(key);
                deletedKeys.add(key);
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
                return;
            }

            byte[] msg = "Method Not Allowed".getBytes();
            exchange.sendResponseHeaders(405, msg.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(msg);
            }
        });
        mockR2Server.start();
        mockEndpoint = "http://127.0.0.1:" + mockR2Server.getAddress().getPort();
    }

    @AfterEach
    void stopMockR2Server() {
        if (mockR2Server != null) {
            mockR2Server.stop(0);
        }
    }

    private R2StorageService createService(boolean configured) {
        AppProperties props = new AppProperties(
            new AppProperties.Jwt("test-jwt-secret-key-at-least-64-bytes-long-for-hs256-signing-2026", 86400000L),
            new AppProperties.Security("test-qr-hmac-secret-2026", "test-invoice-hmac-secret-2026"),
            new AppProperties.Cors(List.of("http://localhost:5173")),
            "http://localhost:8080",
            "https://fe-pet-care.vercel.app",
            new AppProperties.Booking(5, 30000L),
            new AppProperties.Vnpay("TMN", "SECRET", "https://sandbox.vnpayment.vn", "http://localhost:5173"),
            new AppProperties.Mail("", "", "", "PetCare O2O"),
            configured
                ? new AppProperties.R2(
                    "demo-account-id",
                    mockEndpoint,
                    "AKIA_R2_TEST_ACCESS",
                    "SECRET_R2_TEST_KEY_1234567890",
                    "petcare-images",
                    "https://pub-demo.r2.dev",
                    300L,
                    5L * 1024 * 1024
                )
                : new AppProperties.R2("", "", "", "", "", "", 300L, 5L * 1024 * 1024)
        );
        return new R2StorageService(props);
    }

    @Test
    void generatesPresignedPutUrlUploadsDirectlyAndVerifiesViaHeadObject() throws Exception {
        R2StorageService service = createService(true);
        try {
            PresignUploadResponse presign = service.createPresignedUpload(
                new PresignUploadRequest("Hạt Royal Canin 2kg.webp", "image/webp", 2048L, "products")
            );

            assertThat(presign.method()).isEqualTo("PUT");
            assertThat(presign.expiresInSeconds()).isEqualTo(300L);
            assertThat(presign.requiredHeaders()).containsEntry("Content-Type", "image/webp");
            assertThat(presign.objectKey()).matches("^products/\\d{4}/\\d{2}/[a-f0-9]{12}-hat-royal-canin-2kg\\.webp$");
            assertThat(presign.publicUrl()).isEqualTo("https://pub-demo.r2.dev/" + presign.objectKey());
            assertThat(presign.presignedUrl())
                .startsWith(mockEndpoint + "/petcare-images/" + presign.objectKey())
                .contains("X-Amz-Signature=")
                .contains("X-Amz-Expires=300")
                .doesNotContain("x-amz-checksum-crc32");

            // Simulate Frontend uploading image binary directly to Cloudflare R2 via HTTP PUT
            byte[] fakeWebpBytes = "RIFFxxxxWEBPVP8 ".getBytes();
            HttpClient http = HttpClient.newHttpClient();
            HttpRequest putReq = HttpRequest.newBuilder()
                .uri(URI.create(presign.presignedUrl()))
                .header("Content-Type", presign.requiredHeaders().get("Content-Type"))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(fakeWebpBytes))
                .build();
            HttpResponse<Void> putResp = http.send(putReq, HttpResponse.BodyHandlers.discarding());
            assertThat(putResp.statusCode()).isEqualTo(200);
            assertThat(bucketObjects).containsKey(presign.objectKey());

            // Backend verifies Object Key via HeadObject before persisting Product
            String verifiedKey = service.validateAndVerifyImageReference(
                presign.objectKey(),
                null,
                "products",
                "/images/prod-kibble-dog.webp"
            );
            assertThat(verifiedKey).isEqualTo(presign.objectKey());
            assertThat(R2StorageService.extractObjectKey(verifiedKey)).isEqualTo(presign.objectKey());

            // Pasting full R2 Public URL normalizes cleanly back to pure Object Key
            String normalizedFromPublicUrl = service.validateAndVerifyImageReference(
                null,
                "https://pub-demo.r2.dev/" + presign.objectKey(),
                "products",
                "/images/prod-kibble-dog.webp"
            );
            assertThat(normalizedFromPublicUrl).isEqualTo(presign.objectKey());

            // Deleting old object works cleanly
            service.deleteObjectQuietly(presign.objectKey());
            assertThat(deletedKeys).contains(presign.objectKey());
            assertThat(bucketObjects).doesNotContainKey(presign.objectKey());
        } finally {
            service.close();
        }
    }

    @Test
    void validatesFileMetadataAndConfigurationBeforePresigning() {
        R2StorageService unconfigured = createService(false);
        assertThatThrownBy(() -> unconfigured.createPresignedUpload(
            new PresignUploadRequest("cat.webp", "image/webp", 1024L, "products")
        ))
            .isInstanceOf(ApiException.class)
            .extracting(ex -> ((ApiException) ex).getStatus())
            .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

        R2StorageService configured = createService(true);
        try {
            // Disallowed MIME (SVG XSS risk)
            assertThatThrownBy(() -> configured.createPresignedUpload(
                new PresignUploadRequest("logo.svg", "image/svg+xml", 1024L, "products")
            )).isInstanceOf(BadRequestException.class);

            // Extension mismatch
            assertThatThrownBy(() -> configured.createPresignedUpload(
                new PresignUploadRequest("photo.png", "image/jpeg", 1024L, "products")
            )).isInstanceOf(BadRequestException.class);

            // Oversized > 5MB
            assertThatThrownBy(() -> configured.createPresignedUpload(
                new PresignUploadRequest("huge.webp", "image/webp", 6L * 1024 * 1024, "products")
            )).isInstanceOf(BadRequestException.class);

            // Zero size
            assertThatThrownBy(() -> configured.createPresignedUpload(
                new PresignUploadRequest("empty.webp", "image/webp", 0L, "products")
            )).isInstanceOf(BadRequestException.class);

            // Invalid folder
            assertThatThrownBy(() -> configured.createPresignedUpload(
                new PresignUploadRequest("cat.webp", "image/webp", 1024L, "../secrets")
            )).isInstanceOf(BadRequestException.class);
        } finally {
            configured.close();
        }
    }

    @Test
    void rejectsMissingOversizedOrNonImageObjectsOnHeadCheckAndCleansUp() {
        R2StorageService service = createService(true);
        try {
            // 1. Not uploaded yet (404 on R2 HEAD)
            assertThatThrownBy(() -> service.validateAndVerifyImageReference(
                "products/2026/12/abcdef123456-missing.webp",
                null,
                "products",
                "/images/prod-kibble-dog.webp"
            )).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("không tìm thấy Object Key");

            // 2. Oversized object uploaded directly bypassing client size validation -> rejected + deleted
            String oversizedKey = "products/2026/12/abcdef123456-too-big.webp";
            bucketObjects.put(oversizedKey, new StoredObject("image/webp", 8L * 1024 * 1024, new byte[0]));
            assertThatThrownBy(() -> service.validateAndVerifyImageReference(
                oversizedKey,
                null,
                "products",
                "/images/prod-kibble-dog.webp"
            )).isInstanceOf(BadRequestException.class);
            assertThat(deletedKeys).contains(oversizedKey);

            // 3. Wrong MIME uploaded (text/html disguised as .webp) -> rejected + deleted
            String htmlKey = "products/2026/12/abcdef123456-xss.webp";
            bucketObjects.put(htmlKey, new StoredObject("text/html", 120L, "<script>alert(1)</script>".getBytes()));
            assertThatThrownBy(() -> service.validateAndVerifyImageReference(
                htmlKey,
                null,
                "products",
                "/images/prod-kibble-dog.webp"
            )).isInstanceOf(BadRequestException.class);
            assertThat(deletedKeys).contains(htmlKey);

            // 4. Folder mismatch & path traversal
            assertThatThrownBy(() -> service.validateAndVerifyImageReference(
                "services/2026/12/abcdef123456-spa.webp",
                null,
                "products",
                "/images/prod-kibble-dog.webp"
            )).isInstanceOf(BadRequestException.class);

            assertThatThrownBy(() -> service.validateAndVerifyImageReference(
                "products/../etc/passwd.png",
                null,
                "products",
                "/images/prod-kibble-dog.webp"
            )).isInstanceOf(BadRequestException.class);

            // 5. Legacy local asset remains accepted and has null objectKey
            String legacy = service.validateAndVerifyImageReference(
                null,
                "/images/prod-kibble-dog.webp",
                "products",
                "/images/prod-kibble-dog.webp"
            );
            assertThat(legacy).isEqualTo("/images/prod-kibble-dog.webp");
            assertThat(R2StorageService.extractObjectKey(legacy)).isNull();
        } finally {
            service.close();
        }
    }

    @Test
    void supportsUserMediaImagesAndVideosUpTo10MbForChatAndReviews() throws Exception {
        R2StorageService service = createService(true);
        try {
            // 10MB video in chat allowed for CUSTOMER and STAFF
            PresignUploadResponse chatVideo = service.createUserMediaPresignedUpload(
                new PresignUploadRequest("clip-be-corgi.mp4", "video/mp4", 10L * 1024 * 1024, "chat"),
                "CUSTOMER"
            );
            assertThat(chatVideo.objectKey()).matches("^chat/\\d{4}/\\d{2}/[a-f0-9]{12}-clip-be-corgi\\.mp4$");
            assertThat(chatVideo.requiredHeaders()).containsEntry("Content-Type", "video/mp4");

            // Upload video directly to mock R2 and verify via HEAD
            HttpClient http = HttpClient.newHttpClient();
            HttpResponse<Void> putResp = http.send(
                HttpRequest.newBuilder()
                    .uri(URI.create(chatVideo.presignedUrl()))
                    .header("Content-Type", "video/mp4")
                    .PUT(HttpRequest.BodyPublishers.ofByteArray("fake-mp4-binary".getBytes()))
                    .build(),
                HttpResponse.BodyHandlers.discarding()
            );
            assertThat(putResp.statusCode()).isEqualTo(200);

            List<MediaAttachmentDto> verified = service.validateAndVerifyUserMediaAttachments(
                List.of(new MediaAttachmentInput(chatVideo.objectKey(), null, "video/mp4", "clip-be-corgi.mp4", 15L)),
                "chat",
                5
            );
            assertThat(verified).hasSize(1);
            assertThat(verified.get(0).mediaType()).isEqualTo("VIDEO");
            assertThat(verified.get(0).url()).isEqualTo("https://pub-demo.r2.dev/" + chatVideo.objectKey());

            // > 10MB rejected for chat & reviews
            assertThatThrownBy(() -> service.createUserMediaPresignedUpload(
                new PresignUploadRequest("too-big.mp4", "video/mp4", 10L * 1024 * 1024 + 1, "reviews"),
                "CUSTOMER"
            )).isInstanceOf(BadRequestException.class).hasMessageContaining("10MB");

            // STAFF cannot upload to reviews folder
            assertThatThrownBy(() -> service.createUserMediaPresignedUpload(
                new PresignUploadRequest("rev.png", "image/png", 1024L, "reviews"),
                "STAFF"
            )).isInstanceOf(ForbiddenException.class);

            // Folder mismatch rejected on verification
            assertThatThrownBy(() -> service.validateAndVerifyUserMediaAttachments(
                List.of(new MediaAttachmentInput(chatVideo.objectKey(), null, "video/mp4", "clip.mp4", 15L)),
                "reviews",
                5
            )).isInstanceOf(BadRequestException.class);
        } finally {
            service.close();
        }
    }
}
