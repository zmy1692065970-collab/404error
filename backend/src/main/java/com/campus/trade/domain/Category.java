package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.util.UUID;

/**
 * 商品分类（如教材、电子产品）。sortOrder 控制前端筛选项的展示顺序，active=false 的分类不再露出。
 */
@Entity
@Table(name = "category", uniqueConstraints = @UniqueConstraint(name = "uk_category_name", columnNames = "name"))
@Getter
@Setter
@NoArgsConstructor
public class Category
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 分类名，唯一 */
    @Column(nullable = false, unique = true)
    private String name;
    /** 排序值，升序展示 */
    private int sortOrder;
    /** 是否启用；停用后不出现在分类接口里 */
    private boolean active = true;
    public Category(String id, String name, int sortOrder)
    {
        this.id = id;
        this.name = name;
        this.sortOrder = sortOrder;
    }
}