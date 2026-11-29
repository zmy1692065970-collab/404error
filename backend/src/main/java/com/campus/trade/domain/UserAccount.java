package com.campus.trade.domain;

import com.campus.trade.identity.*;

import jakarta.persistence.*;

import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "user_account",
        uniqueConstraints =
                @UniqueConstraint(name = "uk_student_index", columnNames = "student_index"))
@EntityListeners(StudentIndexListener.class)
@Getter
@Setter
@NoArgsConstructor
public class UserAccount {

    @Id private String id = UUID.randomUUID().toString();

    @Column(length = 64)
    private String studentIndex;

    @Convert(converter = EncryptedText.class)
    @Column(nullable = false, length = 1024)
    private String studentId;

    @Column(nullable = false, length = 16)
    private String nickname;

    @Column(nullable = false, length = 2048)
    @Convert(converter = EncryptedText.class)
    private String realName;

    @Column(nullable = false)
    private String college;

    @Convert(converter = EncryptedText.class)
    @Column(length = 2048)
    private String phone;

    @Convert(converter = EncryptedText.class)
    @Column(length = 2048)
    private String email;

    @Column(length = 100)
    private String usualDeliveryPlace;

    private String passwordHash;

    @Enumerated(EnumType.STRING)
    private AccountStatus accountStatus = AccountStatus.UNVERIFIED;

    @Enumerated(EnumType.STRING)
    private VerificationStatus verificationStatus = VerificationStatus.UNVERIFIED;

    private String verificationSource;

    public UserAccount markDemoVerified() {
        this.accountStatus = AccountStatus.ACTIVE;
        this.verificationStatus = VerificationStatus.VERIFIED;
        this.verificationSource = "DEMO_SEED";
        return this;
    }

    @Enumerated(EnumType.STRING)
    private Role role = Role.STUDENT;

    private LocalDateTime createdAt = LocalDateTime.now();

    public UserAccount(
            String studentId,
            String nickname,
            String realName,
            String college,
            String passwordHash,
            Role role) {
        this.studentId = studentId;
        this.nickname = nickname;
        this.realName = realName;
        this.college = college;
        this.passwordHash = passwordHash;
        this.role = role;
    }
}
