package com.petcare.o2o.module.catalog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ComboPackageRepository extends JpaRepository<ComboPackage, UUID> {
    List<ComboPackage> findAllByOrderByCodeAsc();

    Optional<ComboPackage> findByCode(String code);

    Optional<ComboPackage> findBySlug(String slug);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT c FROM ComboPackage c WHERE c.id = :id")
    Optional<ComboPackage> lockById(@org.springframework.data.repository.query.Param("id") UUID id);

    boolean existsByProductId(UUID productId);

    boolean existsByServiceId(UUID serviceId);
}
