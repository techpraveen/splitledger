package com.splitledger.auth.repository;

import com.splitledger.auth.entity.ExpenseGroup;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ExpenseGroupRepository extends JpaRepository<ExpenseGroup, String> {
    Optional<ExpenseGroup> findByInviteCode(String inviteCode);
    boolean existsByInviteCode(String inviteCode);
    List<ExpenseGroup> findByCreatedBy(String createdBy);
}
