package com.petcare.o2o.module.admin;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.admin.AdminDtos.AdminAnalyticsOverviewDto;
import com.petcare.o2o.module.admin.AdminDtos.AdminOrderRecordDto;
import com.petcare.o2o.module.admin.AdminDtos.AdminTrackingEventDto;
import com.petcare.o2o.module.admin.AdminDtos.AdminUserDto;
import com.petcare.o2o.module.admin.AdminDtos.CreateAdminUserRequest;
import com.petcare.o2o.module.admin.AdminDtos.PatchAdminUserRequest;
import com.petcare.o2o.module.admin.AdminDtos.PatchProductRequest;
import com.petcare.o2o.module.admin.AdminDtos.PatchVoucherRequest;
import com.petcare.o2o.module.admin.AdminDtos.ProductUpsertRequest;
import com.petcare.o2o.module.admin.AdminDtos.ServiceUpsertRequest;
import com.petcare.o2o.module.admin.AdminDtos.UpdateAdminUserRequest;
import com.petcare.o2o.module.admin.AdminDtos.UpdateBookingStatusRequest;
import com.petcare.o2o.module.admin.AdminDtos.UpdateOrderStatusRequest;
import com.petcare.o2o.module.admin.AdminDtos.VoucherUpsertRequest;
import com.petcare.o2o.module.catalog.CatalogDtos.PetServiceDto;
import com.petcare.o2o.module.catalog.CatalogDtos.ProductDto;
import com.petcare.o2o.module.order.OrderDtos.VoucherRuleDto;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin Portal", description = "Admin BI analytics, orders/bookings control, catalog & voucher CRUD")
@SecurityRequirement(name = "bearerAuth")
public class AdminController {

    private final AdminAnalyticsService adminAnalyticsService;
    private final AdminManagementService adminManagementService;
    private final OrderOperations operations;
    private final AdminUserService adminUserService;

    public AdminController(
        AdminAnalyticsService adminAnalyticsService,
        AdminManagementService adminManagementService,
        OrderOperations operations,
        AdminUserService adminUserService
    ) {
        this.adminAnalyticsService = adminAnalyticsService;
        this.adminManagementService = adminManagementService;
        this.operations = operations;
        this.adminUserService = adminUserService;
    }

    @GetMapping("/analytics/overview")
    @PreAuthorize("hasAnyRole('ADMIN', 'ANALYTICS_VIEWER')")
    public AdminAnalyticsOverviewDto analyticsOverview(
        @RequestParam(required = false) String periodType,
        @RequestParam(required = false) String anchorDate,
        @RequestParam(required = false) String startDate,
        @RequestParam(required = false) String endDate,
        @RequestParam(required = false) String groupBy,
        @RequestParam(required = false) String range,
        @RequestParam(defaultValue = "ALL") String branchId,
        @RequestParam(defaultValue = "ALL") String utmSource,
        @RequestParam(defaultValue = "ALL") String category,
        @RequestParam(defaultValue = "ALL") String segment,
        @RequestParam(required = false) String month,
        Authentication authentication
    ) {
        boolean admin = authentication.getAuthorities().stream()
            .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        return adminAnalyticsService.getOverview(
            periodType,
            anchorDate,
            startDate,
            endDate,
            groupBy,
            range,
            branchId,
            utmSource,
            category,
            segment,
            month,
            admin
        );
    }

    @GetMapping("/orders")
    public List<AdminOrderRecordDto> listOrders(
        @RequestParam(required = false) String search,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) String paymentMethod,
        @RequestParam(required = false) String branchId,
        @RequestParam(required = false) String utmSource,
        @RequestParam(required = false) String from,
        @RequestParam(required = false) String to,
        @RequestParam(required = false) String segment,
        @RequestParam(required = false) String category
    ) {
        return adminManagementService.listOrders(
            search, status, paymentMethod, branchId, utmSource, from, to, segment, category
        );
    }

    @PatchMapping("/orders/{orderId}/status")
    public AdminOrderRecordDto updateOrderStatus(
        @PathVariable UUID orderId,
        @AuthenticationPrincipal UserPrincipal actor,
        @RequestBody UpdateOrderStatusRequest request
    ) {
        return operations.change(orderId, new OrderOperations.Command(request.status(), null, null,
            "CANCELLED".equals(request.status()) ? "ADMIN_CANCELLED" : null), actor);
    }

    @PatchMapping("/bookings/{bookingId}/status")
    public AdminOrderRecordDto updateBookingStatus(
        @PathVariable UUID bookingId,
        @AuthenticationPrincipal UserPrincipal actor,
        @RequestBody UpdateBookingStatusRequest request
    ) {
        return operations.change(null, new OrderOperations.Command(request.status(), bookingId, null, null), actor);
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDto createProduct(@RequestBody ProductUpsertRequest request) {
        return adminManagementService.createProduct(request);
    }

    @PutMapping("/products/{id}")
    public ProductDto updateProduct(
        @PathVariable UUID id,
        @RequestBody ProductUpsertRequest request
    ) {
        return adminManagementService.updateProduct(id, request);
    }

    @PatchMapping("/products/{id}")
    public ProductDto patchProduct(
        @PathVariable UUID id,
        @RequestBody PatchProductRequest request
    ) {
        return adminManagementService.patchProduct(id, request);
    }

    @DeleteMapping("/products/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(@PathVariable UUID id) {
        adminManagementService.deleteProduct(id);
    }

    @PostMapping("/services")
    @ResponseStatus(HttpStatus.CREATED)
    public PetServiceDto createService(@RequestBody ServiceUpsertRequest request) {
        return adminManagementService.createService(request);
    }

    @PutMapping("/services/{id}")
    public PetServiceDto updateService(
        @PathVariable UUID id,
        @RequestBody ServiceUpsertRequest request
    ) {
        return adminManagementService.updateService(id, request);
    }

    @DeleteMapping("/services/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteService(@PathVariable UUID id) {
        adminManagementService.deleteService(id);
    }

    @GetMapping("/vouchers")
    public List<VoucherRuleDto> listVouchers() {
        return adminManagementService.listVouchers();
    }

    @PostMapping("/vouchers")
    @ResponseStatus(HttpStatus.CREATED)
    public VoucherRuleDto createVoucher(@RequestBody VoucherUpsertRequest request) {
        return adminManagementService.createVoucher(request);
    }

    @PutMapping("/vouchers/{code}")
    public VoucherRuleDto updateVoucher(
        @PathVariable String code,
        @RequestBody VoucherUpsertRequest request
    ) {
        return adminManagementService.updateVoucher(code, request);
    }

    @PatchMapping("/vouchers/{code}")
    public VoucherRuleDto patchVoucher(
        @PathVariable String code,
        @RequestBody(required = false) PatchVoucherRequest request
    ) {
        Boolean nextActive = (request == null || Boolean.TRUE.equals(request.toggleActive()))
            ? null
            : request.active();
        return adminManagementService.patchVoucher(code, nextActive);
    }

    @DeleteMapping("/vouchers/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteVoucher(@PathVariable String code) {
        adminManagementService.deleteVoucher(code);
    }

    @GetMapping("/events")
    public List<AdminTrackingEventDto> listTrackingEvents(
        @RequestParam(required = false) String eventName,
        @RequestParam(required = false) String utmSource,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return adminManagementService.listTrackingEvents(eventName, utmSource, limit);
    }

    @DeleteMapping("/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearTrackingEvents(
        @AuthenticationPrincipal UserPrincipal actor,
        HttpServletRequest httpRequest
    ) {
        adminManagementService.clearTrackingEvents(
            actor != null ? actor.getId() : null,
            com.petcare.o2o.common.util.IpUtils.extractClientIp(httpRequest),
            com.petcare.o2o.common.util.IpUtils.extractUserAgent(httpRequest)
        );
    }

    @GetMapping("/users")
    public List<AdminUserDto> listUsers(
        @RequestParam(required = false) String search,
        @RequestParam(required = false) String role,
        @RequestParam(required = false) String branchId
    ) {
        return adminUserService.listUsers(search, role, branchId);
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminUserDto createUser(
        @RequestBody CreateAdminUserRequest request,
        @AuthenticationPrincipal UserPrincipal actor,
        HttpServletRequest httpRequest
    ) {
        UUID actorId = actor != null ? actor.getId() : null;
        return adminUserService.createUser(request, actorId, httpRequest);
    }

    @PutMapping("/users/{id}")
    public AdminUserDto updateUser(
        @PathVariable UUID id,
        @RequestBody UpdateAdminUserRequest request,
        @AuthenticationPrincipal UserPrincipal actor,
        HttpServletRequest httpRequest
    ) {
        UUID actorId = actor != null ? actor.getId() : null;
        return adminUserService.updateUser(id, request, actorId, httpRequest);
    }

    @PatchMapping("/users/{id}")
    public AdminUserDto patchUserStatus(
        @PathVariable UUID id,
        @RequestBody(required = false) PatchAdminUserRequest request,
        @AuthenticationPrincipal UserPrincipal actor,
        HttpServletRequest httpRequest
    ) {
        Boolean nextActive = (request == null || Boolean.TRUE.equals(request.toggleActive()))
            ? null
            : request.active();
        UUID actorId = actor != null ? actor.getId() : null;
        return adminUserService.patchUserStatus(id, nextActive, actorId, httpRequest);
    }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUser(
        @PathVariable UUID id,
        @AuthenticationPrincipal UserPrincipal actor,
        HttpServletRequest httpRequest
    ) {
        UUID actorId = actor != null ? actor.getId() : null;
        adminUserService.deleteUser(id, actorId, httpRequest);
    }
}
