package com.petcare.o2o.module.booking;

import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/qr")
@Tag(name = "QR Image", description = "HMAC-signed booking QR PNG rendering")
public class QrImageController {

    private final BookingRepository bookingRepository;
    private final QrTokenService qrTokenService;

    public QrImageController(BookingRepository bookingRepository, QrTokenService qrTokenService) {
        this.bookingRepository = bookingRepository;
        this.qrTokenService = qrTokenService;
    }

    @GetMapping(value = "/{bookingId}.png", produces = MediaType.IMAGE_PNG_VALUE)
    @Operation(summary = "Render booking QR code as PNG image (HMAC-signed query)")
    public ResponseEntity<byte[]> getBookingQrPng(
        @PathVariable UUID bookingId,
        @RequestParam("sig") String sig
    ) {
        if (!qrTokenService.verifyQrImageQuery(bookingId, sig)) {
            throw new ForbiddenException("Chữ ký truy cập mã QR không hợp lệ");
        }

        Booking booking = bookingRepository.findById(bookingId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lịch hẹn"));

        byte[] png = qrTokenService.generateQrPng(booking.getQrToken(), 280);
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_PNG)
            .cacheControl(CacheControl.noStore())
            .body(png);
    }
}
