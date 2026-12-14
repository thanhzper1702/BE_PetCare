package com.petcare.o2o.module.affiliate;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.affiliate.AffiliateDtos.AffiliateSummaryDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/affiliate")
@Tag(name = "Affiliate", description = "Customer referral link and commission analytics")
@SecurityRequirement(name = "bearerAuth")
public class AffiliateController {

    private final AffiliateService affiliateService;

    public AffiliateController(AffiliateService affiliateService) {
        this.affiliateService = affiliateService;
    }

    @GetMapping("/summary")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get current user's affiliate referral link, valid clicks, and commission summary")
    public AffiliateSummaryDto getSummary(@AuthenticationPrincipal UserPrincipal principal) {
        return affiliateService.getSummary(principal.getId());
    }
}
