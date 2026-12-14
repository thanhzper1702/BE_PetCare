package com.petcare.o2o.module.order;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.order.OrderDtos.CheckoutRequest;
import com.petcare.o2o.module.order.OrderDtos.CheckoutResponse;
import com.petcare.o2o.module.order.OrderDtos.OrderRecordDto;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final CheckoutService checkoutService;
    private final OrderRepository orderRepository;
    private final OrderMapperService orderMapperService;
    private final InvoicePdfService invoicePdfService;

    public OrderController(
        CheckoutService checkoutService,
        OrderRepository orderRepository,
        OrderMapperService orderMapperService,
        InvoicePdfService invoicePdfService
    ) {
        this.checkoutService = checkoutService;
        this.orderRepository = orderRepository;
        this.orderMapperService = orderMapperService;
        this.invoicePdfService = invoicePdfService;
    }

    @PostMapping("/checkout")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckoutResponse checkout(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody CheckoutRequest request,
        HttpServletRequest httpReq
    ) {
        return checkoutService.checkout(principal, request, httpReq);
    }

    @GetMapping("/me")
    public List<OrderRecordDto> myOrders(@AuthenticationPrincipal UserPrincipal principal) {
        List<Order> orders = orderRepository.findByUserIdOrderByCreatedAtDesc(principal.getId());
        return orderMapperService.toOrderRecordDtos(orders);
    }

    @GetMapping("/{orderId}/invoice.pdf")
    public ResponseEntity<byte[]> downloadInvoicePdf(
        @PathVariable UUID orderId,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        byte[] pdf = invoicePdfService.generateInvoicePdf(orderId, principal);
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"petcare-invoice-" + orderId + ".pdf\"")
            .body(pdf);
    }
}
