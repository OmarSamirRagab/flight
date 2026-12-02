package com.odeysys.common.user.repository;

import com.odeysys.common.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Integer> {

    /** Legacy takes the first match ({@code setMaxResults(1)}); aliases are expected to be unique. */
    Optional<User> findFirstByUserAlias(String userAlias);
}
