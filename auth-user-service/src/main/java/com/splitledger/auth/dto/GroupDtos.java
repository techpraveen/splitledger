package com.splitledger.auth.dto;

import com.splitledger.auth.entity.GroupRole;
import com.splitledger.auth.entity.GroupType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class GroupDtos {
    public record UpdateUpiRequest(
            @NotBlank @Size(max = 100) String upiId
    ) {}

    public record CreateGroupRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull GroupType groupType
    ) {}

    public record JoinGroupRequest(
            @NotBlank @Size(max = 12) String inviteCode
    ) {}

    public record MemberDetail(
            String userId,
            String fullName,
            String email,
            String upiId,
            GroupRole role,
            String avatarUrl,
            String phoneNumber
    ) {
        public MemberDetail(String userId, String fullName, String email, String upiId, GroupRole role, String avatarUrl) {
            this(userId, fullName, email, upiId, role, avatarUrl, null);
        }
        public MemberDetail(String userId, String fullName, String email, String upiId, GroupRole role) {
            this(userId, fullName, email, upiId, role, null, null);
        }
    }

    public record GroupResponse(
            String id,
            String name,
            GroupType groupType,
            String inviteCode,
            String createdBy,
            List<MemberDetail> members
    ) {}

    public record UpdateProfileRequest(
            @NotBlank @Size(max = 100) String fullName,
            @NotBlank @Size(max = 100) String upiId,
            String avatarUrl,
            @Size(max = 20) String phoneNumber
    ) {}
}
