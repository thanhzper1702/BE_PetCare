package com.petcare.o2o.module.admin;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.order.OrderHistory;
import com.petcare.o2o.module.admin.OrderOperations.Command;
import com.petcare.o2o.module.admin.AdminDtos.AdminOrderRecordDto;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/operations/orders")
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
public class OrderOperationsController {
    private final OrderOperations operations;
    private final AdminManagementService admin;

    public OrderOperationsController(OrderOperations operations, AdminManagementService admin) {
        this.operations = operations;
        this.admin = admin;
    }

    @GetMapping
    public List<AdminOrderRecordDto> branchOrders(@AuthenticationPrincipal UserPrincipal actor) {
        if ("ADMIN".equals(actor.getRole())) return admin.listOrders(null, null, null, null);
        if (actor.getBranchId() == null) return List.of();
        return admin.listOrders(null, null, null, actor.getBranchId().toString()).stream()
            .filter(o -> OrderOperations.atBranch(o, actor.getBranchId())).toList();
    }

    @GetMapping("/{id}/history")
    public List<OrderHistory.Entry> history(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal actor) {
        return operations.history(id, actor);
    }

    @PatchMapping("/{id}")
    public AdminOrderRecordDto apply(@PathVariable UUID id, @RequestBody Command request,
            @AuthenticationPrincipal UserPrincipal actor) {
        return operations.change(id, request, actor);
    }
}
