package com.splitledger.ledger.repository;

import com.splitledger.ledger.entity.Expense;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ExpenseRepository extends JpaRepository<Expense, String> {
    List<Expense> findByGroupIdOrderByCreatedAtDesc(String groupId);
}
