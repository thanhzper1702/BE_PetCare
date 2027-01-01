package com.petcare.o2o.module.catalog;

import com.petcare.o2o.common.dto.PaginatedResponse;
import com.petcare.o2o.module.catalog.CatalogDtos.ComboPackageDto;
import com.petcare.o2o.module.catalog.CatalogDtos.PetServiceDto;
import com.petcare.o2o.module.catalog.CatalogDtos.ProductDto;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping("/products")
    public PaginatedResponse<ProductDto> listProducts(
        @RequestParam(required = false) String search,
        @RequestParam(required = false) String category,
        @RequestParam(required = false) String petType,
        @RequestParam(required = false) BigDecimal minPrice,
        @RequestParam(required = false) BigDecimal maxPrice,
        @RequestParam(required = false) Boolean isFlashSale,
        @RequestParam(defaultValue = "featured") String sortBy,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "12") int pageSize
    ) {
        return catalogService.getProducts(search, category, petType, minPrice, maxPrice, isFlashSale, sortBy, page, pageSize);
    }

    @GetMapping("/products/{slug}")
    public ProductDto getProduct(@PathVariable String slug) {
        return catalogService.getProductBySlug(slug);
    }

    @GetMapping("/services")
    public org.springframework.http.ResponseEntity<List<PetServiceDto>> listServices() {
        return org.springframework.http.ResponseEntity.ok()
            .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofSeconds(30)).cachePublic())
            .body(catalogService.getServices());
    }

    @GetMapping("/services/{slug}")
    public PetServiceDto getService(@PathVariable String slug) {
        return catalogService.getServiceBySlug(slug);
    }

    @GetMapping("/combos")
    public org.springframework.http.ResponseEntity<List<ComboPackageDto>> listCombos() {
        return org.springframework.http.ResponseEntity.ok()
            .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofSeconds(30)).cachePublic())
            .body(catalogService.getCombos());
    }
}
