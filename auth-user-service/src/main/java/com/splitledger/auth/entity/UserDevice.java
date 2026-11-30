package com.splitledger.auth.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_devices")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class UserDevice {
    @Id
    @Column(length = 36)
    private String id;

    @Column(name = "user_id", nullable = false, length = 36)
    private String userId;

    @Column(name = "push_token", nullable = false)
    private String pushToken;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DevicePlatform platform;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist @PreUpdate
    void onTouch() {
        if (id == null) id = UUID.randomUUID().toString();
        updatedAt = Instant.now();
    }
}
