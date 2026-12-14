package com.petcare.o2o.module.order;

import com.petcare.o2o.module.order.OrderDtos.VoucherValidateRequest;
import com.petcare.o2o.module.order.OrderDtos.VoucherValidationResult;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/vouchers")
public class VoucherController {

    private final CheckoutService checkoutService;

    public VoucherController(CheckoutService checkoutService) {
        this.checkoutService = checkoutService;
    }

    @PostMapping("/validate")
    public VoucherValidationResult validate(@Valid @RequestBody VoucherValidateRequest request) {
        return checkoutService.validateVoucher(request);
    }
}
