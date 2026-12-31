package com.petcare.o2o.module.order;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VoucherRepository extends JpaRepository<Voucher, UUID> {

    Optional<Voucher> findByCodeIgnoreCase(String code);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Voucher v WHERE upper(v.code)=upper(:code)")
    Optional<Voucher> lockByCode(@Param("code") String code);

    @Modifying
    @Query("""
        UPDATE Voucher v
        SET v.usedCount = v.usedCount + 1
        WHERE v.id = :id
          AND v.active = true
          AND (v.usageLimit IS NULL OR v.usedCount < v.usageLimit)
        """)
    int incrementUsedCountAtomically(@Param("id") UUID id);

    @Modifying
    @Query("""
        UPDATE Voucher v
        SET v.usedCount = CASE WHEN v.usedCount > 0 THEN v.usedCount - 1 ELSE 0 END
        WHERE v.id = :id
        """)
    int decrementUsedCountAtomically(@Param("id") UUID id);
}
