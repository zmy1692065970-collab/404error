package com.campus.trade.repo;

import com.campus.trade.domain.UserAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

/** 用户数据访问。 */
public interface UserRepository extends JpaRepository<UserAccount, String>
{
    /** 按学号查用户（登录、注册查重都用它） */
    Optional<UserAccount> findByStudentId(String studentId);
}