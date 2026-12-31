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
            p.version = p.version + 1
        WHERE p.id = :id
          AND p.stockQty >= :qty
        """)
    int deductStockAtomically(@Param("id") UUID id, @Param("qty") int qty);

    @Modifying
    @Query("""
        UPDATE Product p
        SET p.stockQty = p.stockQty + :qty,
            p.version = p.version + 1
        WHERE p.id = :id
        """)
    int restoreStockAtomically(@Param("id") UUID id, @Param("qty") int qty);
}
