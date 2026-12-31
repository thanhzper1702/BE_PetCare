package com.petcare.o2o.module.order;

import com.petcare.o2o.module.order.OrderDtos.VoucherRuleDto;
import com.petcare.o2o.module.order.OrderDtos.VoucherValidateRequest;
import com.petcare.o2o.module.order.OrderDtos.VoucherValidationResult;
import jakarta.validation.Valid;
import com.petcare.o2o.common.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/vouchers")
public class VoucherController {

    private final CheckoutService checkoutService;
    private final VoucherRepository voucherRepository;

    public VoucherController(CheckoutService checkoutService, VoucherRepository voucherRepository) {
        this.checkoutService = checkoutService;
        this.voucherRepository = voucherRepository;
    }

    @GetMapping
    public List<VoucherRuleDto> listActiveVouchers() {
        LocalDateTime now = LocalDateTime.now();
        return voucherRepository.findAll().stream()
            .filter(v -> Boolean.TRUE.equals(v.getActive()))
            .filter(v -> v.getExpiresAt() == null || !now.isAfter(v.getExpiresAt()))
            .sorted(Comparator.comparing(Voucher::getCode))
            .map(VoucherRuleDto::from)
            .toList();
    }

    @PostMapping("/validate")
    public VoucherValidationResult validate(@AuthenticationPrincipal UserPrincipal actor, @Valid @RequestBody VoucherValidateRequest request) {
        return checkoutService.validateVoucher(request, actor == null ? null : actor.getId());
    }
}
