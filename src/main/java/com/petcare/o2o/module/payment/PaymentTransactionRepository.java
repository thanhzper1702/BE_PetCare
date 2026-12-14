package com.petcare.o2o.module.payment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {
    Optional<PaymentTransaction> findByTxnRef(String txnRef);

    Optional<PaymentTransaction> findTopByOrderIdOrderByCreatedAtDesc(UUID orderId);
}
