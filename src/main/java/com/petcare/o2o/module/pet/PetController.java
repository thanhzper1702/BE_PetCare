package com.petcare.o2o.module.pet;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.pet.PetDtos.CreatePetRequest;
import com.petcare.o2o.module.pet.PetDtos.PetDto;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pets")
@Tag(name = "Pets", description = "Customer pet profiles")
@SecurityRequirement(name = "bearerAuth")
public class PetController {

    private final PetProfileService petProfileService;

    public PetController(PetProfileService petProfileService) {
        this.petProfileService = petProfileService;
    }

    @GetMapping
    public List<PetDto> myPets(@AuthenticationPrincipal UserPrincipal principal) {
        return petProfileService.getMyPets(principal);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PetDto createPet(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody CreatePetRequest request
    ) {
        return petProfileService.createPet(principal, request);
    }

    @PutMapping("/{id}")
    public PetDto updatePet(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable UUID id,
        @Valid @RequestBody CreatePetRequest request
    ) {
        return petProfileService.updatePet(principal, id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePet(
        @AuthenticationPrincipal UserPrincipal principal,
        @PathVariable UUID id
    ) {
        petProfileService.deletePet(principal, id);
    }
}
