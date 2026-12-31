package com.petcare.o2o.module.order;

import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.order.OrderDtos.OrderBookingDto;
import com.petcare.o2o.module.order.OrderDtos.OrderProductItemDto;
import com.petcare.o2o.module.order.OrderDtos.OrderRecordDto;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderMapperService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final PetServiceRepository petServiceRepository;
    private final BranchRepository branchRepository;
    private final AppProperties appProperties;

    public OrderMapperService(
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        PetServiceRepository petServiceRepository,
        BranchRepository branchRepository,
        AppProperties appProperties
    ) {
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.petServiceRepository = petServiceRepository;
        this.branchRepository = branchRepository;
        this.appProperties = appProperties;
    }

    public String computeInvoiceUrlSignature(Order order) {
        return HmacUtil.hmacSha256Hex(
            appProperties.security().invoiceHmacSecret(),
            "INVOICE:" + order.getId() + ":" + order.getOrderCode()
        );
    }

    public boolean verifyInvoiceUrlSignature(Order order, String providedSig) {
        if (order == null || providedSig == null || providedSig.isBlank()) {
            return false;
        }
        String expected = computeInvoiceUrlSignature(order);
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            providedSig.trim().getBytes(StandardCharsets.UTF_8)
        );
    }

    @Transactional(readOnly = true)
    public List<OrderRecordDto> toOrderRecordDtos(List<Order> orders) {
        if (orders.isEmpty()) return List.of();

        List<UUID> orderIds = orders.stream().map(Order::getId).toList();
        Map<UUID, List<OrderItem>> itemsByOrder = orderItemRepository.findByOrderIdIn(orderIds).stream()
            .collect(Collectors.groupingBy(OrderItem::getOrderId));
        Map<UUID, List<Booking>> bookingsByOrder = bookingRepository.findByOrderIdIn(orderIds).stream()
            .collect(Collectors.groupingBy(Booking::getOrderId));

        Map<UUID, String> serviceNames = petServiceRepository.findAll().stream()
            .collect(Collectors.toMap(PetService::getId, PetService::getName));
        Map<UUID, String> branchNames = branchRepository.findAll().stream()
            .collect(Collectors.toMap(Branch::getId, Branch::getName));

        String baseUrl = appProperties.publicBaseUrl().replaceAll("/+$", "");

        return orders.stream().map(ord -> {
            List<OrderProductItemDto> prodDtos = itemsByOrder.getOrDefault(ord.getId(), List.of()).stream()
                .map(it -> new OrderProductItemDto(
                    it.getProductId().toString(),
                    it.getProductNameSnapshot(),
                    it.getQuantity(),
                    it.getUnitPriceSnapshot()
                ))
                .toList();

            List<OrderBookingDto> bkDtos = bookingsByOrder.getOrDefault(ord.getId(), List.of()).stream()
                .map(bk -> new OrderBookingDto(
                    bk.getId().toString(),
                    bk.getServiceId().toString(),
                    bk.getBranchId().toString(),
                    serviceNames.getOrDefault(bk.getServiceId(), "Dịch vụ PetCare"),
                    branchNames.getOrDefault(bk.getBranchId(), "PetCare"),
                    bk.getBookingDate().toString(),
                    bk.getStartTime().format(HH_MM),
                    bk.getEndTime().format(HH_MM),
                    bk.getPetNameSnapshot(),
                    bk.getStatus(),
                    bk.getServicePriceSnapshot(),
                    bk.getQrToken()
                ))
                .toList();

            String sig = computeInvoiceUrlSignature(ord);
            return new OrderRecordDto(
                ord.getId().toString(),
                ord.getOrderCode(),
                ord.getCreatedAt(),
                ord.getExpiresAt(),
                ord.getStatus(),
                ord.getSubtotal(),
                ord.getDiscountAmount(),
                ord.getShippingFee(),
                ord.getTotalAmount(),
                ord.getDeliveryMethod(),
                ord.effectivePaymentMethod(),
                ord.paymentStatus(),
                prodDtos.isEmpty() ? null : ord.getFulfillmentStatus(),
                ord.getRefundStatus(),
                ord.getShippingAddress(),
                ord.getVoucherCode(),
                ord.getUtmSource(),
                ord.getRefCode(),
                baseUrl + "/api/orders/" + ord.getId() + "/invoice.pdf?sig=" + sig,
                ord.recognizesRevenue(),
                prodDtos,
                bkDtos
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    public OrderRecordDto toOrderRecordDto(Order order) {
        return toOrderRecordDtos(List.of(order)).get(0);
    }
}
