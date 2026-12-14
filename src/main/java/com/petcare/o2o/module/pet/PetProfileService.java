package com.petcare.o2o.module.pet;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.pet.PetDtos.CreatePetRequest;
import com.petcare.o2o.module.pet.PetDtos.PetDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PetProfileService {

    private final PetRepository petRepository;

    public PetProfileService(PetRepository petRepository) {
        this.petRepository = petRepository;
    }

    @Transactional(readOnly = true)
    public List<PetDto> getMyPets(UserPrincipal principal) {
        return petRepository.findByUserIdOrderByCreatedAtDesc(principal.getId()).stream()
            .map(PetDto::from)
            .toList();
    }

    @Transactional
    public PetDto createPet(UserPrincipal principal, CreatePetRequest req) {
        Pet pet = new Pet();
        pet.setUserId(principal.getId());
        pet.setName(req.name().trim());
        pet.setSpecies(req.species().trim().toUpperCase(Locale.ROOT));
        pet.setWeightKg(req.weightKg());
        pet.setLastVaccineDate(req.lastVaccineDate());
        pet.setNotes(req.notes());
        return PetDto.from(petRepository.save(pet));
    }

    @Transactional
    public Pet upsertPetForBooking(
        UUID userId,
        String petName,
        String species,
        BigDecimal weightKg,
        LocalDate lastVaccineDate,
        String notes
    ) {
        String normalizedSpecies = (species == null || species.isBlank())
            ? "DOG"
            : species.trim().toUpperCase(Locale.ROOT);
        BigDecimal safeWeight = weightKg != null ? weightKg : BigDecimal.valueOf(5);

        Pet pet = petRepository.findByUserIdAndNameIgnoreCaseAndSpeciesIgnoreCase(userId, petName.trim(), normalizedSpecies)
            .orElseGet(() -> {
                Pet created = new Pet();
                created.setUserId(userId);
                created.setName(petName.trim());
                created.setSpecies(normalizedSpecies);
                return created;
            });
        pet.setWeightKg(safeWeight);
        if (lastVaccineDate != null) {
            pet.setLastVaccineDate(lastVaccineDate);
        }
        if (notes != null && !notes.isBlank()) {
            pet.setNotes(notes.trim());
        }
        return petRepository.save(pet);
    }
}
