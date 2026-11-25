package com.campus.trade.service;

import com.campus.trade.api.*;
import com.campus.trade.domain.*;
import com.campus.trade.repo.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 商品业务：搜索、发布、提交审核、审核、收藏。
 * 这里掌握商品状态机的实际流转规则，Controller 只做参数接收与响应包装。
 */
@Service
public class ItemService
{
    private final ItemRepository items;
    private final CategoryRepository categories;
    private final FavoriteRepository favorites;
    private final AuditRepository audits;
    public ItemService(ItemRepository i, CategoryRepository c, FavoriteRepository f, AuditRepository a)
    {
        items = i;
        categories = c;
        favorites = f;
        audits = a;
    }

    /** 搜索在售商品；q 为空串时按“不过滤关键词”处理 */
    public List<Item> search(String q, String category)
    {
        return items.search(ItemStatus.LISTED, q == null || q.isBlank() ? null : q, category);
    }

    /** 启用中的分类，按排序值升序 */
    public List<Category> categories()
    {
        return categories.findByActiveTrueOrderBySortOrderAsc();
    }

    /** 商品详情，顺带把浏览量 +1 并落库 */
    public Item get(String id)
    {
        Item i = items.findById(id).orElseThrow();
        i.setViewCount(i.getViewCount() + 1);
        return items.save(i);
    }

    /**
     * 发布商品：先校验分类存在（否则 400），再以 DRAFT 状态落库。
     * 新商品不会立刻出现在集市中，需卖家调用 submit 提交审核。
     */
    @Transactional
    public Item create(String seller, ItemRequest r)
    {
        if (!categories.existsById(r.categoryId()))
            throw new IllegalArgumentException("category not found");
        Item i = new Item();
        i.setSellerId(seller);
        i.setCategoryId(r.categoryId());
        i.setTitle(r.title());
        i.setDescription(r.description());
        i.setPrice(r.price());
        i.setItemCondition(r.itemCondition());
        i.setDeliveryMethod(r.deliveryMethod());
        return items.save(i);
    }

    /**
     * 卖家提交审核：只有本人可提交，且只有草稿或被驳回的商品能提交；成功后进入 PENDING_REVIEW 并记录提交时间。
     */
    @Transactional
    public Item submit(String id, String user)
    {
        Item i = items.findById(id).orElseThrow();
        if (!i.getSellerId().equals(user))
            throw new SecurityException("only seller can submit");
        if (i.getStatus() != ItemStatus.DRAFT && i.getStatus() != ItemStatus.REJECTED)
            throw new IllegalArgumentException("item cannot be submitted");
        i.setStatus(ItemStatus.PENDING_REVIEW);
        i.setPublishedAt(LocalDateTime.now());
        return items.save(i);
    }

    /**
     * 审核商品：审核人不能是卖家本人，商品必须处于待审核状态。
     * 通过则上架（LISTED）并记录上架时间，驳回则写入理由（REJECTED）；无论结果都留一条审核记录。
     */
    @Transactional
    public Item audit(String id, String auditor, AuditRequest r)
    {
        Item i = items.findById(id).orElseThrow();
        if (i.getSellerId().equals(auditor))
            throw new SecurityException("seller cannot audit own item");
        if (i.getStatus() != ItemStatus.PENDING_REVIEW)
            throw new IllegalArgumentException("item is not pending review");
        i.setStatus(r.approved() ? ItemStatus.LISTED : ItemStatus.REJECTED);
        i.setRejectReason(r.rejectReason());
        if (r.approved())
            i.setListedAt(LocalDateTime.now());
        AuditRecord a = new AuditRecord();
        a.setItemId(id);
        a.setAuditorId(auditor);
        a.setApproved(r.approved());
        a.setRejectReason(r.rejectReason());
        audits.save(a);
        return items.save(i);
    }

    /** 收藏商品：先确认商品存在，已收藏则不重复插入 */
    @Transactional
    public void favorite(String user, String id)
    {
        items.findById(id).orElseThrow();
        if (favorites.findByUserIdAndItemId(user, id).isEmpty())
            favorites.save(new Favorite(user, id));
    }

    /** 取消收藏：存在才删，幂等 */
    @Transactional
    public void unfavorite(String user, String id)
    {
        favorites.findByUserIdAndItemId(user, id).ifPresent(favorites::delete);
    }

    /** 某用户的收藏列表 */
    public List<Favorite> favorites(String user)
    {
        return favorites.findByUserId(user);
    }
}