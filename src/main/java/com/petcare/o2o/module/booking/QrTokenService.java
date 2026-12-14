package com.petcare.o2o.module.booking;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class QrTokenService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private final String qrSecret;

    public QrTokenService(AppProperties appProperties) {
        this.qrSecret = appProperties.security().qrHmacSecret();
    }

    public String computeBookingSignature(
        UUID bookingId,
        String orderCode,
        String branchCode,
        LocalDate date,
        LocalTime startTime
    ) {
        String payload = bookingId + "|" + orderCode + "|" + branchCode + "|" + date + "|" + startTime.format(HH_MM);
        return HmacUtil.hmacSha256Hex(qrSecret, payload);
    }

    public String buildQrToken(
        String orderCode,
        String branchCode,
        LocalDate date,
        LocalTime startTime,
        String fullSignature
    ) {
        String shortSig = fullSignature.substring(0, 12).toUpperCase();
        return "PETCARE-QR|" + orderCode + "|" + branchCode + "|" + date + "|" + startTime.format(HH_MM) + "|" + shortSig;
    }

    public boolean verifyBookingQr(Booking booking, String orderCode, String branchCode) {
        String expected = computeBookingSignature(
            booking.getId(),
            orderCode,
            branchCode,
            booking.getBookingDate(),
            booking.getStartTime()
        );
        return HmacUtil.constantTimeEquals(expected, booking.getQrSignature());
    }

    public String signQrImageQuery(UUID bookingId) {
        return HmacUtil.hmacSha256Hex(qrSecret, "qr-img:" + bookingId).substring(0, 24);
    }

    public boolean verifyQrImageQuery(UUID bookingId, String sig) {
        if (sig == null || sig.isBlank()) return false;
        return HmacUtil.constantTimeEquals(signQrImageQuery(bookingId), sig);
    }

    public byte[] generateQrPng(String content, int sizePx) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(
                content,
                BarcodeFormat.QR_CODE,
                sizePx,
                sizePx,
                Map.of(EncodeHintType.MARGIN, 1)
            );
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể tạo ảnh mã QR", ex);
        }
    }
}
