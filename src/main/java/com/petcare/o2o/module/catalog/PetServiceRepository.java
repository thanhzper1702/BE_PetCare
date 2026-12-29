package com.petcare.o2o.module.catalog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PetServiceRepository extends JpaRepository<PetService, UUID> {
    java.util.List<PetService> findByCategoryIgnoreCase(String category);


    @EntityGraph(attributePaths = "recommendedProducts")
    List<PetService> findAllByOrderByCodeAsc();

    @EntityGraph(attributePaths = "recommendedProducts")
    Optional<PetService> findBySlug(String slug);

    Optional<PetService> findByCode(String code);

    boolean existsBySlugIgnoreCase(String slug);
}
