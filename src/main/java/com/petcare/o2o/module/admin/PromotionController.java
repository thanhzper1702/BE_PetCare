package com.petcare.o2o.module.admin;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.module.catalog.CatalogDtos.ComboPackageDto;
import com.petcare.o2o.module.catalog.ComboPackage;
import com.petcare.o2o.module.catalog.ComboPackageRepository;
import com.petcare.o2o.module.catalog.FlashSaleService;
import com.petcare.o2o.module.catalog.FlashSaleService.Campaign;
import com.petcare.o2o.module.catalog.FlashSaleService.Input;
import com.petcare.o2o.module.catalog.ProductRepository;
import com.petcare.o2o.module.catalog.PetServiceRepository;
import com.petcare.o2o.module.order.OrderItemRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/promotions")
@PreAuthorize("hasRole('ADMIN')")
public class PromotionController {
    private final FlashSaleService sales;
    private final ComboPackageRepository combos;
    private final ProductRepository products;
    private final PetServiceRepository services;
    private final OrderItemRepository items;

    public PromotionController(FlashSaleService sales, ComboPackageRepository combos, ProductRepository products,
                               PetServiceRepository services, OrderItemRepository items) {
        this.sales = sales;
        this.combos = combos;
        this.products = products;
        this.services = services;
        this.items = items;
    }

    @GetMapping("/flash-sales")
    public List<Campaign> list() { return sales.list(); }

    @PostMapping("/flash-sales")
    public Campaign create(@Valid @RequestBody Input input) { return sales.save(null, input); }

    @PutMapping("/flash-sales/{id}")
    public Campaign update(@PathVariable UUID id, @Valid @RequestBody Input input) { return sales.save(id, input); }

    public record ComboInput(@NotBlank @Size(max=250) String name, @NotBlank @Size(max=400) String tagline,
        @NotNull UUID serviceId, @NotNull UUID productId, @NotNull @Positive @Digits(integer=12,fraction=0) BigDecimal comboPrice,
        @NotNull Boolean active) {}

    @GetMapping("/combos")
    public List<ComboPackageDto> listCombos() {
        return combos.findAllByOrderByCodeAsc().stream().map(ComboPackageDto::from).toList();
    }

    @Transactional
    @PostMapping("/combos")
    public ComboPackageDto createCombo(@Valid @RequestBody ComboInput input) {
        var combo = new ComboPackage();
        UUID id = UUID.randomUUID();
        combo.setId(id);
        combo.setCode("combo_" + id);
        combo.setSlug("combo-" + id);
        return saveCombo(combo, input);
    }

    @Transactional
    @PutMapping("/combos/{id}")
    public ComboPackageDto updateCombo(@PathVariable UUID id, @Valid @RequestBody ComboInput input) {
        var combo = combos.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy combo."));
        if ((!combo.getProductId().equals(input.productId()) || !combo.getServiceId().equals(input.serviceId()))
            && items.existsByComboId(id)) {
            throw new ConflictException("Combo đã có đơn. Hãy tạo combo mới nếu muốn đổi sản phẩm hoặc dịch vụ.");
        }
        return saveCombo(combo, input);
    }

    private ComboPackageDto saveCombo(ComboPackage combo, ComboInput input) {
        var product = products.findById(input.productId()).orElseThrow(() -> new BadRequestException("Sản phẩm không hợp lệ."));
        var service = services.findById(input.serviceId()).orElseThrow(() -> new BadRequestException("Dịch vụ không hợp lệ."));
        BigDecimal total = product.getPrice().add(service.getPrice());
        if (input.active() && total.compareTo(input.comboPrice()) <= 0) {
            throw new BadRequestException("Giá combo phải thấp hơn tổng giá mua lẻ.");
        }
        if (!product.getId().equals(combo.getProductId())) combo.setImageUrl(product.getImageUrl());
        combo.setName(input.name().strip());
        combo.setTagline(input.tagline().strip());
        combo.setProductId(product.getId());
        combo.setServiceId(service.getId());
        combo.setComboPrice(input.comboPrice());
        combo.setOriginalTotal(total);
        combo.setActive(input.active());
        return ComboPackageDto.from(combos.save(combo));
    }
}
