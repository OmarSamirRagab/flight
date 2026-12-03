package com.odeysys.common.otp.repository;

import com.odeysys.common.otp.model.UserOtp;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserOtpRepository extends JpaRepository<UserOtp, Integer> {

    Optional<UserOtp> findByUserId(Integer userId);
}
