package com.campus.trade.domain;

import jakarta.persistence.*;

import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Getter
@NoArgsConstructor
@Table(name = "item_image")
public class ItemImage {
    @Id private String id = UUID.randomUUID().toString();
    private String itemId;
    private String digest;
    private String contentType;
    private int position;

    public ItemImage(String itemId, String digest, String contentType, int position) {
        this.itemId = itemId;
        this.digest = digest;
        this.contentType = contentType;
        this.position = position;
    }
}
