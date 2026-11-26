package com.campus.trade.repo;

import com.campus.trade.domain.UserAccount;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<UserAccount, String> {
    Optional<UserAccount> findByStudentIndex(String studentIndex);

    /** 令牌仅标识账号。请求按数据库中的最新状态授权，不必读取加密的个人信息。 */
    interface Access {
        com.campus.trade.domain.Role getRole();

        com.campus.trade.domain.AccountStatus getAccountStatus();

        com.campus.trade.domain.VerificationStatus getVerificationStatus();
    }

    Optional<Access> findAccessById(String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserAccount u where u.id = :id")
    Optional<UserAccount> lockAccount(@Param("id") String id);
}
