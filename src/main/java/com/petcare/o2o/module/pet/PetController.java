package com.petcare.o2o.module.pet;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.pet.PetDtos.CreatePetRequest;
import com.petcare.o2o.module.pet.PetDtos.PetDto;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pets")
public class PetController {

    private final PetProfileService petProfileService;

    public PetController(PetProfileService petProfileService) {
        this.petProfileService = petProfileService;
    }

    @GetMapping
    public List<PetDto> listMyPets(@AuthenticationPrincipal UserPrincipal principal) {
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
}
