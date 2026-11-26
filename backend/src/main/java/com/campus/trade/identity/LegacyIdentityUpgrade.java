package com.campus.trade.identity;

import org.springframework.boot.*;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** V2 用空索引标识历史行，事务内一次性加密；保留原有限权/封禁，认证来源未知的账号需重新认证。 */
@Component
@Order(-100)
public class LegacyIdentityUpgrade implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PrivateFields crypto;

    public LegacyIdentityUpgrade(JdbcTemplate jdbc, PrivateFields crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    @Transactional
    public void run(ApplicationArguments args) {
        jdbc.query(
                "select id, student_id, real_name, phone, email from user_account where"
                    + " student_index is null for update",
                rs -> {
                    String student = rs.getString("student_id");
                    jdbc.update(
                            "update user_account set student_index=?, student_id=?, real_name=?,"
                                + " phone=?, email=? where id=? and student_index is null",
                            crypto.index(student),
                            crypto.encrypt(student),
                            crypto.encrypt(rs.getString("real_name")),
                            crypto.encrypt(rs.getString("phone")),
                            crypto.encrypt(rs.getString("email")),
                            rs.getString("id"));
                });
    }
}
