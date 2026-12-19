package com.petcare.o2o.module.pet;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.booking.BookingRepository;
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
    private final BookingRepository bookingRepository;

    public PetProfileService(PetRepository petRepository, BookingRepository bookingRepository) {
        this.petRepository = petRepository;
        this.bookingRepository = bookingRepository;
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
        applyFields(pet, req);
        return PetDto.from(petRepository.save(pet));
    }

    @Transactional
    public PetDto updatePet(UserPrincipal principal, UUID petId, CreatePetRequest req) {
        Pet pet = petRepository.findById(petId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ thú cưng."));
        if (!pet.getUserId().equals(principal.getId())) {
            throw new ForbiddenException("Bạn không có quyền chỉnh sửa hồ sơ thú cưng này.");
        }
        applyFields(pet, req);
        return PetDto.from(petRepository.save(pet));
    }

    @Transactional
    public void deletePet(UserPrincipal principal, UUID petId) {
        Pet pet = petRepository.findById(petId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ thú cưng."));
        if (!pet.getUserId().equals(principal.getId())) {
            throw new ForbiddenException("Bạn không có quyền xóa hồ sơ thú cưng này.");
        }
        if (bookingRepository.existsByPetId(petId)) {
            throw new ConflictException("Không thể xóa hồ sơ thú cưng đã phát sinh lịch hẹn trên hệ thống.");
        }
        petRepository.delete(pet);
    }

    private void applyFields(Pet pet, CreatePetRequest req) {
        String normalizedType = normalizePetType(req.petType());
        pet.setName(req.name().trim());
        pet.setSpecies(normalizedType);
        pet.setBreed(req.breed() != null && !req.breed().isBlank() ? req.breed().trim() : null);
        pet.setWeightKg(req.weightKg());
        pet.setLastVaccineDate(req.lastVaccineDate());
        pet.setNotes(req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : null);
    }

    private String normalizePetType(String raw) {
        String upper = raw == null ? "DOG" : raw.trim().toUpperCase(Locale.ROOT);
        if (!"DOG".equals(upper) && !"CAT".equals(upper)) {
            throw new BadRequestException("Loài thú cưng chỉ hỗ trợ DOG hoặc CAT.");
        }
        return upper;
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
