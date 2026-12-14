package com.petcare.o2o.module.notification;

import com.petcare.o2o.common.util.HtmlTemplateRenderer;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.booking.QrTokenService;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.order.Order;
import com.petcare.o2o.module.order.OrderItemRepository;
import com.petcare.o2o.module.order.OrderRepository;
import jakarta.mail.internet.MimeMessage;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final DateTimeFormatter DATE_VN = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_HM = DateTimeFormatter.ofPattern("HH:mm");

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final PetServiceRepository petServiceRepository;
    private final QrTokenService qrTokenService;
    private final HtmlTemplateRenderer renderer;
    private final AppProperties appProperties;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String mailUsername;

    public EmailService(
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        PetServiceRepository petServiceRepository,
        QrTokenService qrTokenService,
        HtmlTemplateRenderer renderer,
        AppProperties appProperties,
        ObjectProvider<JavaMailSender> mailSenderProvider,
        @Value("${spring.mail.username:}") String mailUsername
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.branchRepository = branchRepository;
        this.petServiceRepository = petServiceRepository;
        this.qrTokenService = qrTokenService;
        this.renderer = renderer;
        this.appProperties = appProperties;
        this.mailSenderProvider = mailSenderProvider;
        this.mailUsername = mailUsername;
    }

    @Async
    @Transactional(readOnly = true)
    public void sendOrderConfirmedEmail(UUID orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) return;

        List<Booking> bookings = bookingRepository.findByOrderId(orderId);
        Booking firstBooking = bookings.isEmpty() ? null : bookings.get(0);

        String serviceName = "Đơn hàng Sản phẩm PetCare";
        String petName = "Thú cưng của bạn";
        String branchName = "Hệ thống PetCare O2O";
        String branchAddress = "Nhận hàng / Giao tận nơi";
        String bookingTime = "—";
        String bookingDate = order.getCreatedAt().format(DATE_VN);
        String qrCodeImageUrl = "";
        String qrToken = "";

        if (firstBooking != null) {
            PetService srv = petServiceRepository.findById(firstBooking.getServiceId()).orElse(null);
            Branch br = branchRepository.findById(firstBooking.getBranchId()).orElse(null);
            serviceName = srv != null ? srv.getName() : "Dịch vụ PetCare";
            petName = firstBooking.getPetNameSnapshot();
            branchName = br != null ? br.getName() : "PetCare";
            branchAddress = br != null ? br.getAddress() : "";
            bookingTime = firstBooking.getStartTime().format(TIME_HM) + " - " + firstBooking.getEndTime().format(TIME_HM);
            bookingDate = firstBooking.getBookingDate().format(DATE_VN);
            String sig = qrTokenService.signQrImageQuery(firstBooking.getId());
            qrCodeImageUrl = baseUrl() + "/api/qr/" + firstBooking.getId() + ".png?sig=" + sig;
            qrToken = firstBooking.getQrToken();
        }

        Map<String, String> vars = new HashMap<>();
        vars.put("customerName", order.getCustomerName());
        vars.put("orderCode", order.getOrderCode());
        vars.put("totalAmount", formatVnd(order.getTotalAmount()));
        vars.put("serviceName", serviceName);
        vars.put("petName", petName);
        vars.put("branchName", branchName);
        vars.put("branchAddress", branchAddress);
        vars.put("bookingTime", bookingTime);
        vars.put("bookingDate", bookingDate);
        vars.put("qrCodeImageUrl", qrCodeImageUrl);
        vars.put("qrToken", qrToken);
        vars.put("invoicePdfUrl", baseUrl() + "/api/orders/" + order.getId() + "/invoice.pdf");

        String html = renderer.render("templates/email/booking-order-confirmed.html", vars);
        sendHtml(order.getCustomerEmail(), "Xác nhận Đơn hàng #" + order.getOrderCode() + " - PetCare O2O", html);
    }

    public void sendAbandonedOrderEmail(Order order, int itemCount) {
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
        sendHtml(order.getCustomerEmail(), "Đơn hàng PetCare #" + order.getOrderCode() + " của bạn vẫn đang chờ", html);
    }

    public void sendCareReminderEmail(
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
        sendHtml(toEmail, "Nhắc lịch " + reminderType + " cho bé " + petName + " - PetCare", html);
    }

    private void sendHtml(String to, String subject, String htmlBody) {
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null || mailUsername == null || mailUsername.isBlank()) {
            log.info("[Email Dry-Run] To={}, Subject='{}' (MAIL_USERNAME chưa cấu hình)", to, subject);
            return;
        }
        try {
            MimeMessage msg = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(msg, true, "UTF-8");
            helper.setFrom(mailUsername);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlBody, true);
            sender.send(msg);
            log.info("Đã gửi email '{}' tới {}", subject, to);
        } catch (Exception ex) {
            log.warn("Không thể gửi email tới {}: {}", to, ex.getMessage());
        }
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
