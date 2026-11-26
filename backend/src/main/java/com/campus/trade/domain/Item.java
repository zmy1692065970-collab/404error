package com.campus.trade.domain;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 商品实体（item 表）。
 * 状态流转由 ItemService 控制：新建为 DRAFT，卖家提交后进入 PENDING_REVIEW，管理员审核通过才是 LISTED；
 * 只有 LISTED 的商品能被搜索到、能被下单（下单会立即置为 RESERVED 以锁定库存）。
 */
@Entity
@Table(name = "item")
@Getter
@Setter
@NoArgsConstructor
public class Item
{
    @Id
    private String id = UUID.randomUUID().toString();
    /** 卖家用户 id（UserAccount.id） */
    @Column(nullable = false)
    private String sellerId;
    /** 分类 id，引用 category.id（逻辑关联，非数据库外键） */
    @Column(nullable = false)
    private String categoryId;
    /** 标题，4~40 字（校验见 ItemRequest） */
    @Column(nullable = false, length = 40)
    private String title;
    /** 商品描述，最长 1000 字 */
    @Column(nullable = false, length = 1000)
    private String description;
    /** 售价，范围 0.10~5000.00 */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;
    /** 成色 */
    @Enumerated(EnumType.STRING)
    private ItemCondition itemCondition;
    /** 交付方式 */
    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;
    /** 当前状态，初始为草稿，需卖家提交后才进入审核池 */
    @Enumerated(EnumType.STRING)
    private ItemStatus status = ItemStatus.DRAFT;
    /** 审核驳回理由，重新提交后由审核结果覆盖 */
    private String rejectReason;
    /** 详情页浏览次数，每次 get 自增 */
    private int viewCount;
    /** 卖家提交审核的时间 */
    private LocalDateTime publishedAt;
    /** 审核通过、正式上架的时间 */
    private LocalDateTime listedAt;
    private LocalDateTime createdAt = LocalDateTime.now();
    /**
     * 乐观锁版本号：防止并发修改互相覆盖（如同时下单/审核）。
     */
    @Version
    private long version;
}