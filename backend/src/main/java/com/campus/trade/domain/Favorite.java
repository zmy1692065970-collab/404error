package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 收藏关系：一个用户对一个商品最多一条记录（业务层先查后插，见 ItemService.favorite）。
 */
@Entity
@Table(name = "favorite", uniqueConstraints = @UniqueConstraint(name = "uk_user_item", columnNames = {"user_id", "item_id"}))
@Getter
@Setter
@NoArgsConstructor
public class Favorite
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 收藏人用户 id */
    @Column(name = "user_id")
    private String userId;
    /** 被收藏的商品 id */
    @Column(name = "item_id")
    private String itemId;
    private LocalDateTime createdAt = LocalDateTime.now();
    public Favorite(String userId, String itemId)
    {
        this.userId = userId;
        this.itemId = itemId;
    }
}