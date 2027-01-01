package com.petcare.o2o.module.order;

import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import com.petcare.o2o.module.booking.Booking;
import com.petcare.o2o.module.booking.BookingRepository;
import com.petcare.o2o.module.branch.Branch;
import com.petcare.o2o.module.branch.BranchRepository;
import com.petcare.o2o.module.catalog.PetService;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.catalog.Product;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.order.OrderDtos.OrderBookingDto;
import com.petcare.o2o.module.order.OrderDtos.OrderProductItemDto;
import com.petcare.o2o.module.order.OrderDtos.OrderRecordDto;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderMapperService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final OrderItemRepository orderItemRepository;
    private final BookingRepository bookingRepository;
    private final ProductRepository productRepository;
    private final PetServiceRepository petServiceRepository;
    private final BranchRepository branchRepository;
    private final AppProperties appProperties;

    public OrderMapperService(
        OrderItemRepository orderItemRepository,
        BookingRepository bookingRepository,
        ProductRepository productRepository,
        PetServiceRepository petServiceRepository,
        BranchRepository branchRepository,
        AppProperties appProperties
    ) {
        this.orderItemRepository = orderItemRepository;
        this.bookingRepository = bookingRepository;
        this.productRepository = productRepository;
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
        List<OrderItem> allItems = orderItemRepository.findByOrderIdIn(orderIds);
        Map<UUID, List<OrderItem>> itemsByOrder = allItems.stream()
            .collect(Collectors.groupingBy(OrderItem::getOrderId));
        List<Booking> allBookings = bookingRepository.findByOrderIdIn(orderIds);
        Map<UUID, List<Booking>> bookingsByOrder = allBookings.stream()
            .collect(Collectors.groupingBy(Booking::getOrderId));

        Set<UUID> productIds = allItems.stream()
            .map(OrderItem::getProductId)
            .collect(Collectors.toSet());
        Map<UUID, Product> productsById = productIds.isEmpty()
            ? Map.of()
            : productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        Set<UUID> serviceIds = allBookings.stream()
            .map(Booking::getServiceId)
            .collect(Collectors.toSet());
        Map<UUID, PetService> servicesById = serviceIds.isEmpty()
            ? Map.of()
            : petServiceRepository.findAllById(serviceIds).stream()
                .collect(Collectors.toMap(PetService::getId, Function.identity()));

        Set<UUID> branchIds = allBookings.stream()
            .map(Booking::getBranchId)
            .collect(Collectors.toSet());
        Map<UUID, String> branchNames = branchIds.isEmpty()
            ? Map.of()
            : branchRepository.findAllById(branchIds).stream()
                .collect(Collectors.toMap(Branch::getId, Branch::getName));

        String baseUrl = appProperties.publicBaseUrl().replaceAll("/+$", "");

        return orders.stream().map(ord -> {
            List<OrderProductItemDto> prodDtos = itemsByOrder.getOrDefault(ord.getId(), List.of()).stream()
                .map(it -> {
                    Product product = productsById.get(it.getProductId());
                    return new OrderProductItemDto(
                        it.getProductId().toString(),
                        product != null ? product.getSlug() : null,
                        it.getProductNameSnapshot(),
                        product != null ? product.getImageUrl() : null,
                        it.getQuantity(),
                        it.getUnitPriceSnapshot()
                    );
                })
                .toList();

            List<OrderBookingDto> bkDtos = bookingsByOrder.getOrDefault(ord.getId(), List.of()).stream()
                .map(bk -> {
                    PetService service = servicesById.get(bk.getServiceId());
                    return new OrderBookingDto(
                        bk.getId().toString(),
                        bk.getServiceId().toString(),
                        service != null ? service.getSlug() : null,
                        service != null ? service.getImageUrl() : null,
                        bk.getBranchId().toString(),
                        service != null ? service.getName() : "Dịch vụ PetCare",
                        branchNames.getOrDefault(bk.getBranchId(), "PetCare"),
                        bk.getBookingDate().toString(),
                        bk.getStartTime().format(HH_MM),
                        bk.getEndTime().format(HH_MM),
                        bk.getPetNameSnapshot(),
                        bk.getStatus(),
                        bk.getServicePriceSnapshot(),
                        bk.getQrToken()
                    );
                })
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
