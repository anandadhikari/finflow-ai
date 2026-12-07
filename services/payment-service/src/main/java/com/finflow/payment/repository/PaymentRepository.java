package com.finflow.payment.repository;

import com.finflow.payment.entity.PaymentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    Optional<PaymentEntity> findByTransactionId(UUID transactionId);

    Optional<PaymentEntity> findByGatewayReference(String gatewayReference);
}
