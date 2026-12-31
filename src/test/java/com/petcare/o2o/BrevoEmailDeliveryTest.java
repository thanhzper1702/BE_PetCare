package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.common.util.HtmlTemplateRenderer;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.booking.QrTokenService;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.notification.EmailService;
import com.petcare.o2o.module.order.InvoicePdfService;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderMapperService;
import com.petcare.o2o.module.order.OrderRepository;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

class BrevoEmailDeliveryTest {

    private record CapturedRequest(String method, String apiKey, String contentType, String body) {}

    private HttpServer mockBrevoServer;
    private String mockBrevoUrl;
    private final List<CapturedRequest> captured = new CopyOnWriteArrayList<>();
    private final AtomicInteger mockResponseStatus = new AtomicInteger(201);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void startMockBrevoServer() throws Exception {
        captured.clear();
        mockResponseStatus.set(201);
        mockBrevoServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockBrevoServer.createContext("/v3/smtp/email", exchange -> {
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            captured.add(new CapturedRequest(
                exchange.getRequestMethod(),
                exchange.getRequestHeaders().getFirst("api-key"),
                exchange.getRequestHeaders().getFirst("Content-Type"),
                reqBody
            ));
            int status = mockResponseStatus.get();
            byte[] resp = (status >= 200 && status < 300
                ? "{\"messageId\":\"<mock-brevo-msg-001@petcare.vn>\"}"
                : "{\"code\":\"unauthorized\",\"message\":\"Key not found\"}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        mockBrevoServer.start();
        mockBrevoUrl = "http://127.0.0.1:" + mockBrevoServer.getAddress().getPort() + "/v3/smtp/email";
    }

    @AfterEach
    void stopMockBrevoServer() {
        if (mockBrevoServer != null) {
            mockBrevoServer.stop(0);
        }
    }

    private AppProperties buildProps(String publicBaseUrl, String apiKey, String senderEmail, String senderName) {
        return new AppProperties(
            new AppProperties.Jwt("test-jwt-secret-key-at-least-64-bytes-long-for-hs256-signing-2026", 86400000L),
            new AppProperties.Security("test-qr-hmac-secret-2026", "test-invoice-hmac-secret-2026"),
            new AppProperties.Cors(List.of("http://localhost:5173")),
            publicBaseUrl,
            "https://fe-pet-care.vercel.app",
            new AppProperties.Booking(5, 30000L),
            new AppProperties.Vnpay("TMN", "SECRET", "https://sandbox.vnpayment.vn", "http://localhost:5173"),
            new AppProperties.Mail(apiKey, mockBrevoUrl, senderEmail, senderName),
            new AppProperties.R2("", "", "", "", "", "", 300L, 5242880L)
        );
    }

    @SuppressWarnings("unchecked")
    private EmailService createEmailService(
        AppProperties props,
        UUID orderId,
        UUID bookingId,
        QrTokenService qrTokenService
    ) {
        OrderRepository orderRepo = mock(OrderRepository.class);
        BookingRepository bookingRepo = mock(BookingRepository.class);
        BranchRepository branchRepo = mock(BranchRepository.class);
        PetServiceRepository serviceRepo = mock(PetServiceRepository.class);
        OrderMapperService mapperService = mock(OrderMapperService.class);
        InvoicePdfService pdfService = mock(InvoicePdfService.class);
        ObjectProvider<JavaMailSender> mailSenderProvider = mock(ObjectProvider.class);

        UUID branchId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();

        Order order = new Order();
        order.setId(orderId);
        order.setOrderCode("PC998877");
        order.setCustomerName("Nguyễn Minh Anh");
        order.setCustomerEmail("customer@example.com");
        order.setTotalAmount(new BigDecimal("499000"));
        order.setPaymentMethod("VNPAY");
        order.setCreatedAt(LocalDateTime.of(2026, 12, 21, 10, 0));

        Booking booking = new Booking();
        booking.setId(bookingId);
        booking.setOrderId(orderId);
        booking.setBranchId(branchId);
        booking.setServiceId(serviceId);
        booking.setBookingDate(LocalDate.of(2026, 12, 22));
        booking.setStartTime(LocalTime.of(9, 30));
        booking.setEndTime(LocalTime.of(10, 30));
        booking.setPetNameSnapshot("Mochi");
        booking.setQrToken("PETCARE-QR|PC998877|br_q1|2026-12-22|09:30|ABCDEF123456");

        Branch branch = new Branch();
        branch.setId(branchId);
        branch.setName("PetCare Quận 1");
        branch.setAddress("128 Nguyễn Thị Minh Khai, Q1");

        PetService service = new PetService();
        service.setId(serviceId);
        service.setName("Spa Tắm & Vệ sinh 7 Bước");

        when(orderRepo.findById(orderId)).thenReturn(Optional.of(order));
        when(bookingRepo.findByOrderId(orderId)).thenReturn(List.of(booking));
        when(branchRepo.findById(branchId)).thenReturn(Optional.of(branch));
        when(serviceRepo.findById(serviceId)).thenReturn(Optional.of(service));
        when(mapperService.computeInvoiceUrlSignature(any())).thenReturn("invsig1234567890");
        when(pdfService.generateInvoicePdf(eq(orderId), isNull(), eq("invsig1234567890")))
            .thenReturn("%PDF-1.4 mock-invoice-bytes".getBytes(StandardCharsets.UTF_8));
        when(mailSenderProvider.getIfAvailable()).thenReturn(null);

        return new EmailService(
            orderRepo,
            bookingRepo,
            branchRepo,
            serviceRepo,
            qrTokenService,
            mapperService,
            pdfService,
            new HtmlTemplateRenderer(),
            props,
            mailSenderProvider,
            objectMapper,
            ""
        );
    }

    @Test
    void sendsOrderConfirmationViaBrevoWithPublicQrUrlAndBase64Attachments() throws Exception {
        AppProperties props = buildProps(
            "https://petcare-api.onrender.com",
            "xkeysib-test-api-key-999",
            "petcare.sender@gmail.com",
            "PetCare O2O"
        );
        QrTokenService qrTokenService = new QrTokenService(props);
        UUID orderId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        EmailService emailService = createEmailService(props, orderId, bookingId, qrTokenService);

        emailService.sendOrderConfirmedEmail(orderId);

        assertThat(captured).hasSize(1);
        CapturedRequest req = captured.get(0);
        assertThat(req.method()).isEqualTo("POST");
        assertThat(req.apiKey()).isEqualTo("xkeysib-test-api-key-999");
        assertThat(req.contentType()).isEqualTo("application/json");

        JsonNode json = objectMapper.readTree(req.body());
        assertThat(json.path("sender").path("email").asText()).isEqualTo("petcare.sender@gmail.com");
        assertThat(json.path("sender").path("name").asText()).isEqualTo("PetCare O2O");
        assertThat(json.path("to").get(0).path("email").asText()).isEqualTo("customer@example.com");
        assertThat(json.path("subject").asText()).contains("#PC998877");

        String expectedQrSig = qrTokenService.signQrImageQuery(bookingId);
        String expectedQrUrl = "https://petcare-api.onrender.com/api/qr/" + bookingId + ".png?sig=" + expectedQrSig;
        assertThat(json.path("htmlContent").asText()).contains("src=\"" + expectedQrUrl + "\"");
        assertThat(qrTokenService.verifyQrImageQuery(bookingId, expectedQrSig)).isTrue();

        JsonNode attachments = json.path("attachment");
        assertThat(attachments.isArray()).isTrue();
        assertThat(attachments.size()).isEqualTo(2);
        assertThat(attachments.get(0).path("name").asText()).isEqualTo("qr-checkin-PC998877.png");
        byte[] decodedQr = Base64.getDecoder().decode(attachments.get(0).path("content").asText());
        assertThat(decodedQr[0]).isEqualTo((byte) 0x89);
        assertThat(decodedQr[1]).isEqualTo((byte) 0x50);

        assertThat(attachments.get(1).path("name").asText()).isEqualTo("petcare-invoice-PC998877.pdf");
        String decodedPdf = new String(
            Base64.getDecoder().decode(attachments.get(1).path("content").asText()),
            StandardCharsets.UTF_8
        );
        assertThat(decodedPdf).startsWith("%PDF-1.4");
    }

    @Test
    void usesCidPlaceholderWhenTestingBrevoFromLocalhost() throws Exception {
        AppProperties props = buildProps(
            "http://localhost:8080",
            "xkeysib-local-key",
            "petcare.sender@gmail.com",
            "PetCare O2O"
        );
        QrTokenService qrTokenService = new QrTokenService(props);
        UUID orderId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        EmailService emailService = createEmailService(props, orderId, bookingId, qrTokenService);

        emailService.sendOrderConfirmedEmail(orderId);

        assertThat(captured).hasSize(1);
        JsonNode json = objectMapper.readTree(captured.get(0).body());
        assertThat(json.path("htmlContent").asText()).contains("src=\"cid:qr-checkin-PC998877.png\"");
        assertThat(json.path("htmlContent").asText()).doesNotContain("localhost:8080/api/qr/");
        assertThat(json.path("attachment").size()).isEqualTo(2);
    }

    @Test
    void sendsPlainHtmlReminderViaBrevoWithoutAttachmentField() throws Exception {
        AppProperties props = buildProps(
            "https://petcare-api.onrender.com",
            "xkeysib-reminder-key",
            "petcare.sender@gmail.com",
            "PetCare O2O"
        );
        QrTokenService qrTokenService = new QrTokenService(props);
        EmailService emailService = createEmailService(props, UUID.randomUUID(), UUID.randomUUID(), qrTokenService);

        assertThat(emailService.sendCareReminderEmail(
            "minhanh@petcare.vn",
            "Nguyễn Minh Anh",
            "VACCINE",
            "Mochi",
            "PetCare Quận 1",
            "Tiêm phòng 7 bệnh",
            "srv_vaccine",
            "br_q1",
            "25/12/2026"
        )).isTrue();

        assertThat(captured).hasSize(1);
        JsonNode json = objectMapper.readTree(captured.get(0).body());
        assertThat(json.has("attachment")).isFalse();
        assertThat(json.path("to").get(0).path("email").asText()).isEqualTo("minhanh@petcare.vn");
        assertThat(json.path("htmlContent").asText()).contains("Mochi");
    }

    @Test
    void skipsBrevoWhenApiKeyBlankAndHandlesHttpErrorGracefully() {
        AppProperties dryRunProps = buildProps("https://petcare-api.onrender.com", "", "petcare@gmail.com", "PetCare");
        EmailService dryRunService = createEmailService(
            dryRunProps,
            UUID.randomUUID(),
            UUID.randomUUID(),
            new QrTokenService(dryRunProps)
        );
        assertThat(dryRunService.sendCareReminderEmail(
            "user@example.com", "User", "SPA", "Milo", "Q1", "Spa", "srv_1", "br_1", "25/12/2026"
        )).isFalse();
        assertThat(captured).isEmpty();

        mockResponseStatus.set(401);
        AppProperties errProps = buildProps("https://petcare-api.onrender.com", "bad-key", "petcare@gmail.com", "PetCare");
        EmailService errService = createEmailService(
            errProps,
            UUID.randomUUID(),
            UUID.randomUUID(),
            new QrTokenService(errProps)
        );
        assertThat(errService.sendCareReminderEmail(
            "user@example.com", "User", "SPA", "Milo", "Q1", "Spa", "srv_1", "br_1", "25/12/2026"
        )).isFalse();
        assertThat(captured).hasSize(1);
    }
}
