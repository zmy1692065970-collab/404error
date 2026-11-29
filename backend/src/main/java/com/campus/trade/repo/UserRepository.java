package com.campus.trade.repo;

import com.campus.trade.domain.UserAccount;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface UserRepository extends JpaRepository<UserAccount, String> {
    Optional<UserAccount> findByStudentIndex(String studentIndex);

    /** 商品和订单只读取展示字段，避免加载联系方式等私密资料。 */
    interface PublicProfile {
        String getId();
        String getNickname();
        String getCollege();
    }

    List<PublicProfile> findPublicProfilesByIdIn(Collection<String> ids);

    default Map<String, PublicProfile> publicProfiles(Set<String> ids) {
        if (ids.isEmpty()) return Map.of();
        var profiles = new HashMap<String, PublicProfile>();
        findPublicProfilesByIdIn(ids).forEach(profile -> profiles.put(profile.getId(), profile));
        return profiles;
    }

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
