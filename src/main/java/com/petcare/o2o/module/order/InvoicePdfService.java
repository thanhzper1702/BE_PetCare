package com.petcare.o2o.module.order;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.exception.UnauthorizedException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.booking.QrTokenService;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvoicePdfService {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");
    private static final List<String> UNICODE_FONT_CANDIDATES = List.of(
        "fonts/DejaVuSans.ttf",
        "com/lowagie/text/pdf/fonts/DejaVuSans.ttf",
        "liberation/LiberationSans-Regular.ttf",
        "fonts/LiberationSans-Regular.ttf"
    );

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final BranchRepository branchRepository;
    private final PetServiceRepository petServiceRepository;
    private final QrTokenService qrTokenService;
    private final OrderMapperService orderMapperService;

    public InvoicePdfService(
        OrderRepository orderRepository,
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        BranchRepository branchRepository,
        PetServiceRepository petServiceRepository,
        QrTokenService qrTokenService,
        OrderMapperService orderMapperService
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.branchRepository = branchRepository;
        this.petServiceRepository = petServiceRepository;
        this.qrTokenService = qrTokenService;
        this.orderMapperService = orderMapperService;
    }

    @Transactional(readOnly = true)
    public byte[] generateInvoicePdf(UUID orderId, UserPrincipal principal) {
        return generateInvoicePdf(orderId, principal, null);
    }

    @Transactional(readOnly = true)
    public byte[] generateInvoicePdf(UUID orderId, UserPrincipal principal, String urlSig) {
        if (principal == null && (urlSig == null || urlSig.isBlank())) {
            throw new UnauthorizedException("Vui lòng đăng nhập để tải hóa đơn.");
        }
        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn hàng."));

        boolean hasValidSig = urlSig != null && !urlSig.isBlank() && orderMapperService.verifyInvoiceUrlSignature(order, urlSig);
        boolean isOwnerOrAdmin = principal != null
            && ("ADMIN".equals(principal.getRole()) || order.getUserId().equals(principal.getId()));
        if (!isOwnerOrAdmin && !hasValidSig) {
            throw new ForbiddenException("Bạn không có quyền tải hóa đơn của đơn hàng này.");
        }

        List<OrderItem> items = orderItemRepository.findByOrderId(orderId);
        List<Booking> bookings = bookingRepository.findByOrderId(orderId);

        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(doc, baos);
            doc.open();

            BaseFont baseFont = resolveUnicodeFont();
            Font titleFont = new Font(baseFont, 18, Font.BOLD, new Color(19, 78, 74));
            Font headingFont = new Font(baseFont, 12, Font.BOLD, new Color(13, 148, 136));
            Font bodyFont = new Font(baseFont, 10, Font.NORMAL, new Color(30, 41, 59));
            Font boldFont = new Font(baseFont, 10, Font.BOLD, new Color(15, 23, 42));
            Font smallFont = new Font(baseFont, 8, Font.NORMAL, new Color(100, 116, 139));

            Paragraph title = new Paragraph("HOA DON DIEN TU PETCARE O2O", titleFont);
            title.setAlignment(Element.ALIGN_CENTER);
            doc.add(title);

            Paragraph sub = new Paragraph("Ma don hang: #" + order.getOrderCode() + "  |  Trang thai: " + order.getStatus(), boldFont);
            sub.setAlignment(Element.ALIGN_CENTER);
            sub.setSpacingAfter(14);
            doc.add(sub);

            doc.add(new Paragraph("Khach hang: " + order.getCustomerName() + " (" + order.getCustomerPhone() + ")", bodyFont));
            doc.add(new Paragraph("Email: " + order.getCustomerEmail(), bodyFont));
            doc.add(new Paragraph("Ngay tao: " + order.getCreatedAt().format(DT_FMT) + "  |  Nhan hang: " + order.getDeliveryMethod(), bodyFont));
            if (order.getShippingAddress() != null && !order.getShippingAddress().isBlank()) {
                doc.add(new Paragraph("Dia chi giao: " + order.getShippingAddress(), bodyFont));
            }
            doc.add(new Paragraph(" ", bodyFont));

            java.util.Map<UUID, PetService> serviceMap = bookings.isEmpty()
                ? java.util.Map.of()
                : petServiceRepository.findAllById(
                    bookings.stream().map(Booking::getServiceId).collect(java.util.stream.Collectors.toSet())
                ).stream().collect(java.util.stream.Collectors.toMap(PetService::getId, s -> s));
            java.util.Map<UUID, Branch> branchMap = bookings.isEmpty()
                ? java.util.Map.of()
                : branchRepository.findAllById(
                    bookings.stream().map(Booking::getBranchId).collect(java.util.stream.Collectors.toSet())
                ).stream().collect(java.util.stream.Collectors.toMap(Branch::getId, b -> b));

            if (!bookings.isEmpty()) {
                Paragraph bkHeading = new Paragraph("Lich hen Dich vu tai Chi nhanh", headingFont);
                bkHeading.setSpacingAfter(6);
                doc.add(bkHeading);
                for (Booking bk : bookings) {
                    PetService srv = serviceMap.get(bk.getServiceId());
                    Branch br = branchMap.get(bk.getBranchId());
                    String line = String.format(
                        "- %s | Be %s | %s (%s %s-%s) | %s",
                        srv != null ? srv.getName() : "Dich vu",
                        bk.getPetNameSnapshot(),
                        br != null ? br.getName() : "Chi nhanh",
                        bk.getBookingDate(),
                        bk.getStartTime(),
                        bk.getEndTime(),
                        formatVnd(bk.getServicePriceSnapshot())
                    );
                    doc.add(new Paragraph(line, bodyFont));
                }
                doc.add(new Paragraph(" ", bodyFont));
            }

            if (!items.isEmpty()) {
                Paragraph prHeading = new Paragraph("Chi tiet San pham", headingFont);
                prHeading.setSpacingAfter(6);
                doc.add(prHeading);

                PdfPTable table = new PdfPTable(new float[] { 5f, 1.2f, 2f, 2.2f });
                table.setWidthPercentage(100);
                addHeaderCell(table, "San pham", boldFont);
                addHeaderCell(table, "SL", boldFont);
                addHeaderCell(table, "Don gia", boldFont);
                addHeaderCell(table, "Thanh tien", boldFont);

                for (OrderItem it : items) {
                    table.addCell(new PdfPCell(new Phrase(it.getProductNameSnapshot(), bodyFont)));
                    table.addCell(new PdfPCell(new Phrase(String.valueOf(it.getQuantity()), bodyFont)));
                    table.addCell(new PdfPCell(new Phrase(formatVnd(it.getUnitPriceSnapshot()), bodyFont)));
                    BigDecimal lineTotal = it.getUnitPriceSnapshot().multiply(BigDecimal.valueOf(it.getQuantity()));
                    table.addCell(new PdfPCell(new Phrase(formatVnd(lineTotal), bodyFont)));
                }
                doc.add(table);
                doc.add(new Paragraph(" ", bodyFont));
            }

            doc.add(new Paragraph("Tam tinh: " + formatVnd(order.getSubtotal()), bodyFont));
            doc.add(new Paragraph("Tong giam gia (Cross-sell + Voucher): -" + formatVnd(order.getDiscountAmount()), bodyFont));
            doc.add(new Paragraph("Phi van chuyen: " + formatVnd(order.getShippingFee()), bodyFont));
            Paragraph total = new Paragraph("TONG THANH TOAN: " + formatVnd(order.getTotalAmount()), headingFont);
            total.setSpacingAfter(12);
            doc.add(total);

            if (!bookings.isEmpty()) {
                for (Booking bk : bookings) {
                    byte[] qrBytes = qrTokenService.generateQrPng(bk.getQrToken(), 140);
                    Image qrImg = Image.getInstance(qrBytes);
                    qrImg.scaleAbsolute(110, 110);
                    doc.add(qrImg);
                    doc.add(new Paragraph(
                        "QR Check-in (" + bk.getPetNameSnapshot() + " - " + bk.getBookingDate() + " " + bk.getStartTime() + "): " + bk.getQrToken(),
                        smallFont
                    ));
                }
            }

            String sig = order.getInvoiceSignature() != null ? order.getInvoiceSignature() : "PENDING_SIGNATURE";
            Paragraph sigPara = new Paragraph("Chu ky so xac thuc (HMAC-SHA256): " + sig, smallFont);
            sigPara.setSpacingBefore(12);
            doc.add(sigPara);

            doc.close();
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể tạo hóa đơn PDF: " + ex.getMessage(), ex);
        }
    }

    private void addHeaderCell(PdfPTable table, String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(new Color(240, 253, 250));
        cell.setPadding(6);
        table.addCell(cell);
    }

    private BaseFont resolveUnicodeFont() throws Exception {
        for (String path : UNICODE_FONT_CANDIDATES) {
            ClassPathResource res = new ClassPathResource(path);
            if (res.exists()) {
                try (var is = res.getInputStream()) {
                    byte[] bytes = is.readAllBytes();
                    return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, bytes, null);
                }
            }
        }
        return BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
    }

    private String formatVnd(BigDecimal amount) {
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        return nf.format(amount != null ? amount.longValue() : 0L) + " VND";
    }
}
