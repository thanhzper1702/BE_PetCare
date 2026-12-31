package com.petcare.o2o.module.notification;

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
import com.petcare.o2o.module.order.InvoicePdfService;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderMapperService;
import com.petcare.o2o.module.order.OrderRepository;
import jakarta.mail.internet.MimeMessage;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final DateTimeFormatter DATE_VN = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_HM = DateTimeFormatter.ofPattern("HH:mm");
    private static final String QR_CONTENT_ID = "qrCheckin";
    private static final String DEFAULT_BREVO_API_URL = "https://api.brevo.com/v3/smtp/email";
    private static final String DEFAULT_SENDER_NAME = "PetCare O2O";

    private final OrderRepository orderRepository;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final PetServiceRepository petServiceRepository;
    private final QrTokenService qrTokenService;
    private final OrderMapperService orderMapperService;
    private final InvoicePdfService invoicePdfService;
    private final HtmlTemplateRenderer renderer;
    private final AppProperties appProperties;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final ObjectMapper objectMapper;
    private final String mailUsername;
    private final HttpClient httpClient;

    public EmailService(
        OrderRepository orderRepository,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        PetServiceRepository petServiceRepository,
        QrTokenService qrTokenService,
        OrderMapperService orderMapperService,
        InvoicePdfService invoicePdfService,
        HtmlTemplateRenderer renderer,
        AppProperties appProperties,
        ObjectProvider<JavaMailSender> mailSenderProvider,
        ObjectMapper objectMapper,
        @Value("${spring.mail.username:}") String mailUsername
    ) {
        this.orderRepository = orderRepository;
        this.bookingRepository = bookingRepository;
        this.branchRepository = branchRepository;
        this.petServiceRepository = petServiceRepository;
        this.qrTokenService = qrTokenService;
        this.orderMapperService = orderMapperService;
        this.invoicePdfService = invoicePdfService;
        this.renderer = renderer;
        this.appProperties = appProperties;
        this.mailSenderProvider = mailSenderProvider;
        this.objectMapper = objectMapper;
        this.mailUsername = mailUsername;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    }

    public record OrderConfirmedEmailPayload(
        String toEmail,
        String subject,
        String htmlBody,
        String orderCode,
        String invoicePdfUrl,
        byte[] inlineQrPng,
        byte[] invoicePdfBytes
    ) {}

    @Transactional(readOnly = true)
    public OrderConfirmedEmailPayload buildOrderConfirmedEmailPayload(UUID orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) return null;

        List<Booking> bookings = bookingRepository.findByOrderId(orderId);
        Booking firstBooking = bookings.isEmpty() ? null : bookings.get(0);

        String serviceName = "Đơn hàng Sản phẩm PetCare";
        String petName = "Thú cưng của bạn";
        String branchName = "Hệ thống PetCare O2O";
        String branchAddress = "Nhận hàng / Giao tận nơi";
        String bookingTime = "—";
        String bookingDate = order.getCreatedAt().format(DATE_VN);
        byte[] qrPngBytes = null;
        String qrCodeImageUrl = "";
        String qrToken = "";
        String qrBlockStyle = "display:none;";

        if (firstBooking != null) {
            PetService srv = petServiceRepository.findById(firstBooking.getServiceId()).orElse(null);
            Branch br = branchRepository.findById(firstBooking.getBranchId()).orElse(null);
            serviceName = srv != null ? srv.getName() : "Dịch vụ PetCare";
            petName = firstBooking.getPetNameSnapshot();
            branchName = br != null ? br.getName() : "PetCare";
            branchAddress = br != null ? br.getAddress() : "";
            bookingTime = firstBooking.getStartTime().format(TIME_HM) + " - " + firstBooking.getEndTime().format(TIME_HM);
            bookingDate = firstBooking.getBookingDate().format(DATE_VN);
            qrPngBytes = qrTokenService.generateQrPng(firstBooking.getQrToken(), 220);
            if (isBrevoEnabled()) {
                if (isPublicBaseUrl()) {
                    String qrSig = qrTokenService.signQrImageQuery(firstBooking.getId());
                    qrCodeImageUrl = baseUrl() + "/api/qr/" + firstBooking.getId() + ".png?sig=" + qrSig;
                } else {
                    qrCodeImageUrl = "cid:qr-checkin-" + order.getOrderCode() + ".png";
                }
            } else {
                qrCodeImageUrl = "cid:" + QR_CONTENT_ID;
            }
            qrToken = firstBooking.getQrToken();
            qrBlockStyle = "";
        }

        String invoiceSig = orderMapperService.computeInvoiceUrlSignature(order);
        String invoicePdfUrl = baseUrl() + "/api/orders/" + order.getId() + "/invoice.pdf?sig=" + invoiceSig;

        byte[] pdfBytes = null;
        try {
            pdfBytes = invoicePdfService.generateInvoicePdf(order.getId(), null, invoiceSig);
        } catch (Exception ex) {
            log.warn("Không thể tạo PDF đính kèm cho đơn {}: {}", order.getOrderCode(), ex.getMessage());
        }

        String totalFormatted = formatVnd(order.getTotalAmount());
        boolean isPayAtStore = !"VNPAY".equalsIgnoreCase(order.getPaymentMethod());
        String paymentMethodLabel = switch (order.effectivePaymentMethod()) {
            case "COD" -> "Thanh toán khi nhận hàng (COD)";
            case "PAY_AT_STORE" -> "Thanh toán tại chi nhánh";
            default -> "VNPay";
        };
        String paymentVerb = isPayAtStore ? "đã được xác nhận giữ chỗ" : "đã hoàn tất thanh toán";

        Map<String, String> vars = new HashMap<>();
        vars.put("customerName", order.getCustomerName());
        vars.put("orderCode", order.getOrderCode());
        vars.put("totalAmount", totalFormatted);
        vars.put("paymentMethodLabel", paymentMethodLabel);
        vars.put("paymentVerb", paymentVerb);
        vars.put("serviceName", serviceName);
        vars.put("petName", petName);
        vars.put("branchName", branchName);
        vars.put("branchAddress", branchAddress);
        vars.put("bookingTime", bookingTime);
        vars.put("bookingDate", bookingDate);
        vars.put("qrCodeImageUrl", qrCodeImageUrl);
        vars.put("qrToken", qrToken);
        vars.put("qrBlockStyle", qrBlockStyle);
        vars.put("invoicePdfUrl", invoicePdfUrl);

        String html = renderer.render("templates/email/booking-order-confirmed.html", vars);
        String subject = "Xác nhận Đơn hàng #" + order.getOrderCode() + " - PetCare O2O";
        return new OrderConfirmedEmailPayload(
            order.getCustomerEmail(),
            subject,
            html,
            order.getOrderCode(),
            invoicePdfUrl,
            qrPngBytes,
            pdfBytes
        );
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderConfirmed(OrderConfirmedEvent event) {
        if (event != null && event.orderId() != null) {
            sendOrderConfirmedEmail(event.orderId());
        }
    }

    @Async
    @Transactional(readOnly = true)
    public void sendOrderConfirmedEmail(UUID orderId) {
        OrderConfirmedEmailPayload payload = buildOrderConfirmedEmailPayload(orderId);
        if (payload == null) return;
        sendHtmlWithAttachments(
            payload.toEmail(),
            payload.subject(),
            payload.htmlBody(),
            "qr-checkin-" + payload.orderCode() + ".png",
            payload.inlineQrPng(),
            "petcare-invoice-" + payload.orderCode() + ".pdf",
            payload.invoicePdfBytes()
        );
    }

    public boolean sendAbandonedOrderEmail(Order order, int itemCount) {
        String resumeUrl = feUrl() + "/gio-hang?utm_source=email&utm_medium=automation&utm_campaign=abandoned_cart";
        Map<String, String> vars = Map.of(
            "customerName", order.getCustomerName(),
            "itemCount", String.valueOf(Math.max(1, itemCount)),
            "cartTotal", formatVnd(order.getTotalAmount()),
            "voucherCode", "PETCARE15",
            "voucherDescription", "Giảm 15% (tối đa 100.000đ) cho đơn từ 300.000đ",
            "resumeCartUtmUrl", resumeUrl
        );
        String html = renderer.render("templates/email/abandoned-cart-reminder.html", vars);
        return sendHtml(order.getCustomerEmail(), "Đơn hàng PetCare #" + order.getOrderCode() + " của bạn vẫn đang chờ", html);
    }

    public boolean sendCareReminderEmail(
        String toEmail,
        String customerName,
        String reminderType,
        String petName,
        String branchName,
        String serviceName,
        String serviceId,
        String branchId,
        String dueDateStr
    ) {
        String rebookUrl = feUrl()
            + "/dat-lich?branchId=" + branchId
            + "&serviceId=" + serviceId
            + "&utm_source=email&utm_medium=retention&utm_campaign=pet_care_reminder";

        Map<String, String> vars = Map.of(
            "customerName", customerName,
            "reminderType", reminderType,
            "petName", petName,
            "lastBranchName", branchName,
            "recommendedServiceName", serviceName,
            "dueDate", dueDateStr,
            "rebookUtmUrl", rebookUrl
        );
        String html = renderer.render("templates/email/vaccine-spa-reminder.html", vars);
        return sendHtml(toEmail, "Nhắc lịch " + reminderType + " cho bé " + petName + " - PetCare", html);
    }

    private boolean sendHtml(String to, String subject, String htmlBody) {
        return sendHtmlWithAttachments(to, subject, htmlBody, null, null, null, null);
    }

    private boolean sendHtmlWithAttachments(
        String to,
        String subject,
        String htmlBody,
        String qrFilename,
        byte[] inlineQrPng,
        String pdfFilename,
        byte[] pdfBytes
    ) {
        if (to == null || to.isBlank() || to.toLowerCase(java.util.Locale.ROOT).endsWith(".invalid")) {
            log.warn("[Email] Bỏ qua gửi email '{}' vì thiếu địa chỉ người nhận", subject);
            return false;
        }

        String brevoApiKey = resolveBrevoApiKey();
        if (!brevoApiKey.isBlank()) {
            String senderEmail = resolveSenderEmail();
            if (senderEmail.isBlank()) {
                log.warn(
                    "[Brevo] BREVO_API_KEY đã cấu hình nhưng thiếu MAIL_SENDER_EMAIL (hoặc MAIL_USERNAME). Bỏ qua gửi '{}' tới {}",
                    subject,
                    to
                );
                return false;
            }
            return sendViaBrevoApi(
                brevoApiKey,
                senderEmail,
                resolveSenderName(),
                to,
                subject,
                htmlBody,
                qrFilename,
                inlineQrPng,
                pdfFilename,
                pdfBytes
            );
        }

        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null || mailUsername == null || mailUsername.isBlank()) {
            log.info("[Email Dry-Run] To={}, Subject='{}' (BREVO_API_KEY và MAIL_USERNAME chưa cấu hình)", to, subject);
            return false;
        }
        try {
            MimeMessage msg = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                msg,
                MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                "UTF-8"
            );
            helper.setFrom(mailUsername);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlBody, true);
            if (inlineQrPng != null && inlineQrPng.length > 0) {
                helper.addInline(QR_CONTENT_ID, new ByteArrayResource(inlineQrPng), "image/png");
            }
            if (pdfBytes != null && pdfBytes.length > 0 && pdfFilename != null) {
                helper.addAttachment(pdfFilename, new ByteArrayResource(pdfBytes), "application/pdf");
            }
            sender.send(msg);
            return true;
        } catch (Exception ex) {
            log.warn("[SMTP] Không thể gửi email tới {}: {}", to, ex.getMessage());
        }
        return false;
    }

    private boolean sendViaBrevoApi(
        String apiKey,
        String senderEmail,
        String senderName,
        String to,
        String subject,
        String htmlBody,
        String qrFilename,
        byte[] inlineQrPng,
        String pdfFilename,
        byte[] pdfBytes
    ) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sender", Map.of("name", senderName, "email", senderEmail));
            body.put("to", List.of(Map.of("email", to.trim())));
            body.put("subject", subject);
            body.put("htmlContent", htmlBody);

            List<Map<String, String>> attachments = new ArrayList<>();
            if (inlineQrPng != null && inlineQrPng.length > 0 && qrFilename != null && !qrFilename.isBlank()) {
                attachments.add(Map.of(
                    "name", qrFilename,
                    "content", Base64.getEncoder().encodeToString(inlineQrPng)
                ));
            }
            if (pdfBytes != null && pdfBytes.length > 0 && pdfFilename != null && !pdfFilename.isBlank()) {
                attachments.add(Map.of(
                    "name", pdfFilename,
                    "content", Base64.getEncoder().encodeToString(pdfBytes)
                ));
            }
            if (!attachments.isEmpty()) {
                body.put("attachment", attachments);
            }

            String jsonPayload = objectMapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(resolveBrevoApiUrl()))
                .timeout(Duration.ofSeconds(20))
                .header("api-key", apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return true;
            } else {
                log.warn("[Brevo] Gửi email '{}' tới {} thất bại (HTTP {}): {}", subject, to, status, response.body());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("[Brevo] Bị ngắt khi gửi email '{}' tới {}: {}", subject, to, ex.getMessage());
        } catch (Exception ex) {
            log.warn("[Brevo] Lỗi kết nối khi gửi email '{}' tới {}: {}", subject, to, ex.getMessage());
        }
        return false;
    }

    private String resolveBrevoApiKey() {
        if (appProperties.mail() == null || appProperties.mail().brevoApiKey() == null) {
            return "";
        }
        return appProperties.mail().brevoApiKey().trim();
    }

    private String resolveBrevoApiUrl() {
        if (appProperties.mail() != null
            && appProperties.mail().brevoApiUrl() != null
            && !appProperties.mail().brevoApiUrl().isBlank()) {
            return appProperties.mail().brevoApiUrl().trim();
        }
        return DEFAULT_BREVO_API_URL;
    }

    private String resolveSenderEmail() {
        if (appProperties.mail() != null
            && appProperties.mail().senderEmail() != null
            && !appProperties.mail().senderEmail().isBlank()) {
            return appProperties.mail().senderEmail().trim();
        }
        return mailUsername != null ? mailUsername.trim() : "";
    }

    private String resolveSenderName() {
        if (appProperties.mail() != null
            && appProperties.mail().senderName() != null
            && !appProperties.mail().senderName().isBlank()) {
            return appProperties.mail().senderName().trim();
        }
        return DEFAULT_SENDER_NAME;
    }

    private boolean isBrevoEnabled() {
        return !resolveBrevoApiKey().isBlank() && !resolveSenderEmail().isBlank();
    }

    private boolean isPublicBaseUrl() {
        String url = baseUrl().toLowerCase(Locale.ROOT);
        return (url.startsWith("https://") || url.startsWith("http://"))
            && !url.contains("://localhost")
            && !url.contains("://127.0.0.1")
            && !url.contains("://0.0.0.0");
    }

    private String formatVnd(BigDecimal amount) {
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        return nf.format(amount != null ? amount.longValue() : 0L) + "₫";
    }

    private String baseUrl() {
        return appProperties.publicBaseUrl().replaceAll("/+$", "");
    }

    private String feUrl() {
        return appProperties.feBaseUrl().replaceAll("/+$", "");
    }
}
