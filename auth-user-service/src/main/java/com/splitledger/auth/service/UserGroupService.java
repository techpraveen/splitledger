package com.splitledger.auth.service;

import com.splitledger.auth.dto.AuthDtos.UserSummary;
import com.splitledger.auth.dto.GroupDtos.*;
import com.splitledger.auth.entity.*;
import com.splitledger.auth.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class UserGroupService {
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final SecureRandom random = new SecureRandom();

    private final UserRepository userRepository;
    private final ExpenseGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redisTemplate;

    @Value("${app.services.settlement-url:http://settlement-wallet-service:9083}")
    private String settlementServiceUrl;

    @Transactional(readOnly = true)
    public UserSummary getUserSummary(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
        return new UserSummary(user.getId(), user.getFullName(), user.getEmail(), user.getUpiId(), user.getAvatarUrl(), user.getPhoneNumber());
    }

    @Transactional
    public UserSummary updateProfile(String userId, String fullName, String upiId, String avatarUrl, String phoneNumber) {
        String cleanName = fullName == null ? "" : fullName.trim();
        String cleanUpi = upiId == null ? "" : upiId.trim();
        if (cleanName.isBlank()) throw new IllegalArgumentException("Full name cannot be empty");
        if (!cleanUpi.contains("@") || cleanUpi.length() < 4) {
            throw new IllegalArgumentException("Enter a valid UPI ID (e.g., name@okicici)");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        if (phoneNumber != null) {
            String normalizedPhone = AuthService.normalizeOptionalPhone(phoneNumber);
            if (normalizedPhone != null && !normalizedPhone.equals(user.getPhoneNumber())
                    && userRepository.existsByPhoneNumber(normalizedPhone)) {
                throw new IllegalArgumentException("Contact number is already linked to another account");
            }
            user.setPhoneNumber(normalizedPhone);
        }
        user.setFullName(cleanName);
        user.setUpiId(cleanUpi);
        if (avatarUrl != null) user.setAvatarUrl(avatarUrl.isBlank() ? null : avatarUrl.trim());
        User saved = userRepository.save(user);
        return new UserSummary(saved.getId(), saved.getFullName(), saved.getEmail(), saved.getUpiId(), saved.getAvatarUrl(), saved.getPhoneNumber());
    }

    @Transactional
    public UserSummary updateUpiId(String userId, String upiId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
        user.setUpiId(upiId.trim());
        userRepository.save(user);
        return new UserSummary(user.getId(), user.getFullName(), user.getEmail(), user.getUpiId(), user.getAvatarUrl());
    }

    @Transactional
    public void deleteAccountPermanently(String userId, String rawPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException("Password is required to permanently delete your account");
        }
        if (user.getPasswordHash() == null || user.getPasswordHash().isBlank()) {
            throw new IllegalArgumentException("No password set on this Google account. Use Forgot Password on the login screen to set a password first.");
        }
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new IllegalArgumentException("Incorrect password. Account deletion aborted.");
        }

        Map<String, Object> eligibility;
        try {
            eligibility = RestClient.create()
                    .get()
                    .uri(settlementServiceUrl + "/api/v1/settlements/users/{userId}/deletion-eligibility", userId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to verify settlement status right now. Please try again shortly.");
        }

        boolean eligible = eligibility != null && Boolean.TRUE.equals(eligibility.get("eligible"));
        if (!eligible) {
            String reason = eligibility != null && eligibility.get("reason") != null
                    ? String.valueOf(eligibility.get("reason"))
                    : "Cannot delete account while debts or pending settlements remain.";
            throw new IllegalStateException(reason);
        }

        // Transfer ownership of any groups created by this user to another remaining member, or delete empty groups
        for (ExpenseGroup group : groupRepository.findByCreatedBy(userId)) {
            List<GroupMember> remainingMembers = memberRepository.findByIdGroupId(group.getId()).stream()
                    .filter(gm -> !gm.getId().getUserId().equals(userId))
                    .toList();
            if (remainingMembers.isEmpty()) {
                groupRepository.delete(group);
            } else {
                GroupMember nextOwner = remainingMembers.get(0);
                nextOwner.setRole(GroupRole.ADMIN);
                memberRepository.save(nextOwner);
                group.setCreatedBy(nextOwner.getId().getUserId());
                groupRepository.save(group);
            }
        }

        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            String lowerEmail = user.getEmail().trim().toLowerCase();
            redisTemplate.delete("reg:pending:" + lowerEmail);
            redisTemplate.delete("otp:rate:" + lowerEmail);
        }

        userRepository.delete(user);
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
                    return new MemberDetail(u.getId(), u.getFullName(), u.getEmail(), u.getUpiId(), gm.getRole(), u.getAvatarUrl(), u.getPhoneNumber());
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
