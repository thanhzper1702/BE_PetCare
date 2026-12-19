package com.petcare.o2o.module.pet;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class PetDtos {

    private PetDtos() {}

    public record CreatePetRequest(
        @NotBlank(message = "Tên thú cưng không được để trống")
        String name,
        @NotBlank(message = "Loài thú cưng (DOG/CAT) không được để trống")
        @JsonAlias("species")
        String petType,
        String breed,
        @NotNull(message = "Cân nặng không được để trống")
        @DecimalMin(value = "0.2", message = "Cân nặng tối thiểu 0.2kg")
        BigDecimal weightKg,
        LocalDate lastVaccineDate,
        String notes
    ) {}

    public record PetDto(
        String id,
        String name,
        String petType,
        String breed,
        BigDecimal weightKg,
        LocalDate lastVaccineDate,
        String notes,
        LocalDateTime createdAt
    ) {
        public static PetDto from(Pet p) {
            return new PetDto(
                p.getId().toString(),
                p.getName(),
                p.getSpecies(),
                p.getBreed(),
                p.getWeightKg(),
                p.getLastVaccineDate(),
                p.getNotes(),
                p.getCreatedAt()
            );
        }
    }
}
