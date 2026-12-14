package com.petcare.o2o.module.pet;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PetRepository extends JpaRepository<Pet, UUID> {
    List<Pet> findByUserIdOrderByCreatedAtDesc(UUID userId);

    Optional<Pet> findByUserIdAndNameIgnoreCaseAndSpeciesIgnoreCase(UUID userId, String name, String species);

    Optional<Pet> findByIdAndUserId(UUID id, UUID userId);
}
