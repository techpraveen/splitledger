package com.splitledger.auth.controller;

import com.splitledger.auth.dto.AuthDtos.DeleteAccountRequest;
import com.splitledger.auth.dto.AuthDtos.UserSummary;
import com.splitledger.auth.dto.GroupDtos.*;
import com.splitledger.auth.service.UserGroupService;
import com.splitledger.events.SplitLedgerHeaders;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class UserGroupController {
    private final UserGroupService userGroupService;

    @GetMapping("/users/me")
    public UserSummary me(@RequestHeader(SplitLedgerHeaders.USER_ID) String userId) {
        return userGroupService.getUserSummary(userId);
    }

    @GetMapping("/users/{userId}")
    public UserSummary getUserById(@PathVariable String userId) {
        return userGroupService.getUserSummary(userId);
    }

    @PatchMapping("/users/me")
    public UserSummary updateProfile(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @Valid @RequestBody UpdateProfileRequest req) {
        return userGroupService.updateProfile(userId, req.fullName(), req.upiId(), req.avatarUrl(), req.phoneNumber());
    }

    @PatchMapping("/users/me/upi")
    public UserSummary updateUpi(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @Valid @RequestBody UpdateUpiRequest req) {
        return userGroupService.updateUpiId(userId, req.upiId());
    }

    @DeleteMapping("/users/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMyAccount(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @Valid @RequestBody DeleteAccountRequest req) {
        userGroupService.deleteAccountPermanently(userId, req.password());
    }

    @PostMapping("/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public GroupResponse createGroup(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @Valid @RequestBody CreateGroupRequest req) {
        return userGroupService.createGroup(userId, req);
    }

    @PostMapping("/groups/join")
    public GroupResponse joinGroup(
            @RequestHeader(SplitLedgerHeaders.USER_ID) String userId,
            @Valid @RequestBody JoinGroupRequest req) {
        return userGroupService.joinGroup(userId, req.inviteCode());
    }

    @GetMapping("/groups")
    public List<GroupResponse> myGroups(@RequestHeader(SplitLedgerHeaders.USER_ID) String userId) {
        return userGroupService.getUserGroups(userId);
    }

    @GetMapping("/groups/{groupId}")
    public GroupResponse groupDetails(@PathVariable String groupId) {
        return userGroupService.getGroupDetails(groupId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> handleBadRequest(IllegalArgumentException ex) {
        return Map.of("error", ex.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> handleConflict(IllegalStateException ex) {
        return Map.of("error", ex.getMessage());
    }
}
