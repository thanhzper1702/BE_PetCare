package com.petcare.o2o.module.branch;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BranchRepository extends JpaRepository<Branch, UUID> {

    @EntityGraph(attributePaths = "servicesAvailable")
    List<Branch> findAllByOrderByCodeAsc();

    @EntityGraph(attributePaths = "servicesAvailable")
    Optional<Branch> findBySlug(String slug);

    @EntityGraph(attributePaths = "servicesAvailable")
    Optional<Branch> findByCode(String code);

    @EntityGraph(attributePaths = "servicesAvailable")
    Optional<Branch> findWithServicesById(UUID id);
}
