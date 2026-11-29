package com.campus.trade.identity;

import com.campus.trade.domain.UserAccount;

import jakarta.persistence.*;

import org.springframework.stereotype.Component;

@Component
public class StudentIndexListener {
    private final PrivateFields fields;

    public StudentIndexListener(PrivateFields fields) {
        this.fields = fields;
    }

    @PrePersist
    public void index(UserAccount user) {
        user.setStudentIndex(fields.index(user.getStudentId()));
    }
}
