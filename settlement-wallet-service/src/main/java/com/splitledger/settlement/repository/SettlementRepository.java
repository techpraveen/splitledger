package com.splitledger.settlement.repository;

import com.splitledger.settlement.entity.Settlement;
import com.splitledger.settlement.entity.SettlementStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface SettlementRepository extends JpaRepository<Settlement, String> {
    Optional<Settlement> findByIdempotencyKey(String idempotencyKey);
    List<Settlement> findByGroupIdOrderByCreatedAtDesc(String groupId);
    List<Settlement> findByPayeeIdAndStatusOrderByUpdatedAtDesc(String payeeId, SettlementStatus status);
    List<Settlement> findByPayerIdOrderByUpdatedAtDesc(String payerId);
    List<Settlement> findByPayeeIdOrderByUpdatedAtDesc(String payeeId);
}
