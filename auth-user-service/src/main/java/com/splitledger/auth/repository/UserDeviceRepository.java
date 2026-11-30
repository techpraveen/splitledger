package com.splitledger.auth.repository;

import com.splitledger.auth.entity.UserDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface UserDeviceRepository extends JpaRepository<UserDevice, String> {
    Optional<UserDevice> findByUserIdAndPushToken(String userId, String pushToken);
    List<UserDevice> findByUserId(String userId);
}
