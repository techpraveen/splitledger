package com.splitledger.auth.repository;

import com.splitledger.auth.entity.GroupMember;
import com.splitledger.auth.entity.GroupMemberId;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface GroupMemberRepository extends JpaRepository<GroupMember, GroupMemberId> {
    List<GroupMember> findByIdUserId(String userId);
    List<GroupMember> findByIdGroupId(String groupId);
}
