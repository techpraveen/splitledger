package com.splitledger.settlement.repository;

import com.splitledger.settlement.entity.GroupLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface GroupLedgerEntryRepository extends JpaRepository<GroupLedgerEntry, String> {
    boolean existsBySourceIdAndUserIdAndEntryType(String sourceId, String userId, String entryType);
    List<GroupLedgerEntry> findByGroupId(String groupId);
    List<GroupLedgerEntry> findByUserId(String userId);
}
