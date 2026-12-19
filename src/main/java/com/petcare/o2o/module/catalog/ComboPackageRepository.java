package com.petcare.o2o.module.catalog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ComboPackageRepository extends JpaRepository<ComboPackage, UUID> {
    List<ComboPackage> findAllByOrderByCodeAsc();

    Optional<ComboPackage> findByCode(String code);

    Optional<ComboPackage> findBySlug(String slug);

    boolean existsByProductId(UUID productId);

    boolean existsByServiceId(UUID serviceId);
}
