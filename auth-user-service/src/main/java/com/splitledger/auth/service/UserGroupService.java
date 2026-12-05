package com.splitledger.auth.service;

import com.splitledger.auth.dto.AuthDtos.UserSummary;
import com.splitledger.auth.dto.GroupDtos.*;
import com.splitledger.auth.entity.*;
import com.splitledger.auth.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.List;

@Service
@RequiredArgsConstructor
public class UserGroupService {
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final SecureRandom random = new SecureRandom();

    private final UserRepository userRepository;
    private final ExpenseGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;

    @Transactional(readOnly = true)
    public UserSummary getUserSummary(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
        return new UserSummary(user.getId(), user.getFullName(), user.getEmail(), user.getUpiId());
    }

    @Transactional
    public UserSummary updateProfile(String userId, String fullName, String upiId) {
        String cleanName = fullName == null ? "" : fullName.trim();
        String cleanUpi = upiId == null ? "" : upiId.trim();
        if (cleanName.isBlank()) throw new IllegalArgumentException("Full name cannot be empty");
        if (!cleanUpi.contains("@") || cleanUpi.length() < 4) {
            throw new IllegalArgumentException("Enter a valid UPI ID (e.g., name@okicici)");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        user.setFullName(cleanName);
        user.setUpiId(cleanUpi);
        User saved = userRepository.save(user);
        return new UserSummary(saved.getId(), saved.getFullName(), saved.getEmail(), saved.getUpiId());
    }

    @Transactional
    public UserSummary updateUpiId(String userId, String upiId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
        user.setUpiId(upiId.trim());
        userRepository.save(user);
        return new UserSummary(user.getId(), user.getFullName(), user.getEmail(), user.getUpiId());
    }

    @Transactional
    public GroupResponse createGroup(String creatorUserId, CreateGroupRequest req) {
        if (!userRepository.existsById(creatorUserId)) {
            throw new IllegalArgumentException("Creator user not found");
        }
        ExpenseGroup group = ExpenseGroup.builder()
                .name(req.name().trim())
                .groupType(req.groupType())
                .inviteCode(generateUniqueInviteCode())
                .createdBy(creatorUserId)
                .build();
        group = groupRepository.save(group);

        GroupMember adminMember = GroupMember.builder()
                .id(new GroupMemberId(group.getId(), creatorUserId))
                .role(GroupRole.ADMIN)
                .build();
        memberRepository.save(adminMember);

        return getGroupDetails(group.getId());
    }

    @Transactional
    public GroupResponse joinGroup(String userId, String inviteCode) {
        ExpenseGroup group = groupRepository.findByInviteCode(inviteCode.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("Invalid invite code"));

        GroupMemberId memberId = new GroupMemberId(group.getId(), userId);
        if (!memberRepository.existsById(memberId)) {
            memberRepository.save(GroupMember.builder()
                    .id(memberId)
                    .role(GroupRole.MEMBER)
                    .build());
        }
        return getGroupDetails(group.getId());
    }

    @Transactional(readOnly = true)
    public GroupResponse getGroupDetails(String groupId) {
        ExpenseGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new IllegalArgumentException("Group not found"));

        List<MemberDetail> members = memberRepository.findByIdGroupId(groupId).stream()
                .map(gm -> {
                    User u = userRepository.findById(gm.getId().getUserId()).orElseThrow();
                    return new MemberDetail(u.getId(), u.getFullName(), u.getEmail(), u.getUpiId(), gm.getRole());
                })
                .toList();

        return new GroupResponse(
                group.getId(), group.getName(), group.getGroupType(),
                group.getInviteCode(), group.getCreatedBy(), members
        );
    }

    @Transactional(readOnly = true)
    public List<GroupResponse> getUserGroups(String userId) {
        return memberRepository.findByIdUserId(userId).stream()
                .map(gm -> getGroupDetails(gm.getId().getGroupId()))
                .toList();
    }

    private String generateUniqueInviteCode() {
        String code;
        do {
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                sb.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
            }
            code = sb.toString();
        } while (groupRepository.existsByInviteCode(code));
        return code;
    }
}
