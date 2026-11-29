package com.campus.trade.identity;

import jakarta.persistence.*;

import org.springframework.stereotype.Component;

@Component
@Converter
public class EncryptedText implements AttributeConverter<String, String> {
    private final PrivateFields fields;

    public EncryptedText(PrivateFields fields) {
        this.fields = fields;
    }

    public String convertToDatabaseColumn(String value) {
        return fields.encrypt(value);
    }

    public String convertToEntityAttribute(String value) {
        return fields.decrypt(value);
    }
}
