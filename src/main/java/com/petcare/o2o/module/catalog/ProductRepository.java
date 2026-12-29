package com.petcare.o2o.module.catalog;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {
    java.util.List<Product> findByCategoryIgnoreCase(String category);


    Optional<Product> findBySlug(String slug);

    Optional<Product> findByCode(String code);

    boolean existsBySkuIgnoreCase(String sku);

    boolean existsBySlugIgnoreCase(String slug);

    @Modifying
    @Query("""
        UPDATE Product p
        SET p.stockQty = p.stockQty - :qty,
            p.flashSaleSold = CASE WHEN p.isFlashSale = true THEN p.flashSaleSold + :qty ELSE p.flashSaleSold END,
            p.version = p.version + 1
        WHERE p.id = :id
          AND p.stockQty >= :qty
          AND (p.isFlashSale = false OR p.flashSaleLimit IS NULL OR p.flashSaleSold + :qty <= p.flashSaleLimit)
        """)
    int deductStockAtomically(@Param("id") UUID id, @Param("qty") int qty);

    @Modifying
    @Query("""
        UPDATE Product p
        SET p.stockQty = p.stockQty + :qty,
            p.flashSaleSold = CASE
                WHEN p.isFlashSale = true AND p.flashSaleSold >= :qty THEN p.flashSaleSold - :qty
                WHEN p.isFlashSale = true THEN 0
                ELSE p.flashSaleSold
            END,
            p.version = p.version + 1
        WHERE p.id = :id
        """)
    int restoreStockAtomically(@Param("id") UUID id, @Param("qty") int qty);
}
