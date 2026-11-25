package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 用户账号。学号 studentId 是登录名且全站唯一；密码只存 BCrypt 哈希。
 * 角色 role 与状态 accountStatus 决定能做什么（见 SecurityConfig、AdminController）。
 */
@Entity
@Table(name = "user_account", uniqueConstraints = @UniqueConstraint(name = "uk_student_id", columnNames = "student_id"))
@Getter
@Setter
@NoArgsConstructor
public class UserAccount
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 学号：唯一，用作登录账号 */
    @Column(nullable = false, length = 12)
    private String studentId;
    /** 昵称，展示用，2~16 字 */
    @Column(nullable = false, length = 16)
    private String nickname;
    /** 真实姓名，交易纠纷时供校方核对 */
    @Column(nullable = false)
    private String realName;
    /** 所属学院 */
    @Column(nullable = false)
    private String college;
    /** 联系电话，可选 */
    private String phone;
    /** 邮箱，可选 */
    private String email;
    /** BCrypt 密码哈希，绝不存明文 */
    private String passwordHash;
    /** 账号状态，注册后默认正常 */
    @Enumerated(EnumType.STRING)
    private AccountStatus accountStatus = AccountStatus.ACTIVE;
    /** 角色，注册接口只能创建 STUDENT */
    @Enumerated(EnumType.STRING)
    private Role role = Role.STUDENT;
    private LocalDateTime createdAt = LocalDateTime.now();
    public UserAccount(String studentId, String nickname, String realName, String college, String passwordHash, Role role)
    {
        this.studentId = studentId;
        this.nickname = nickname;
        this.realName = realName;
        this.college = college;
        this.passwordHash = passwordHash;
        this.role = role;
    }
}