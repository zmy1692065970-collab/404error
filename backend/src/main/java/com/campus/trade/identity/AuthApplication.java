package com.campus.trade.identity;

import jakarta.persistence.*;

import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "auth_application")
@Getter
@Setter
public class AuthApplication {
    public enum Stage {
        CHECKING,
        INVALID,
        UNAVAILABLE,
        MANUAL,
        APPROVED,
        REJECTED,
        EXPIRED
    }

    @Id private String id = UUID.randomUUID().toString();

    @Column(nullable = false)
    private String userId;

    @Enumerated(EnumType.STRING)
    private Stage stage;

    private String source;

    @Convert(converter = EncryptedText.class)
    @Column(length = 1024)
    private String email;

    private int failures;
    private int attempt;
    private LocalDateTime unavailableSince;
    private LocalDateTime submittedAt = LocalDateTime.now();
    private LocalDateTime lastAttemptAt;
}
