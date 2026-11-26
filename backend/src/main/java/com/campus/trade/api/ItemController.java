package com.campus.trade.api;

import com.campus.trade.domain.*;
import com.campus.trade.repo.CategoryRepository;
import com.campus.trade.service.ItemService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * 商品接口：浏览、发布、提交审核、收藏。
 * 其中 GET /items/** 与 GET /categories 是公开接口（见 SecurityConfig），其余需要登录。
 */
@RestController
@RequestMapping("/api")
public class ItemController
{
    private final ItemService service;
    private final CategoryRepository categories;
    public ItemController(ItemService s, CategoryRepository c)
    {
        service = s;
        categories = c;
    }

    /** 商品搜索：只返回 LISTED 状态的商品；q 对标题/描述模糊匹配，category 精确匹配分类 */
    @GetMapping("/items")
    public ApiResponse<?> search(@RequestParam(required = false) String q, @RequestParam(required = false) String category)
    {
        return ApiResponse.ok(service.search(q, category));
    }

    /** 商品详情，同时把浏览量 +1 */
    @GetMapping("/items/{id}")
    public ApiResponse<?> get(@PathVariable String id)
    {
        return ApiResponse.ok(service.get(id));
    }

    /** 启用中的分类列表，按 sortOrder 升序 */
    @GetMapping("/categories")
    public ApiResponse<?> categories()
    {
        return ApiResponse.ok(categories.findByActiveTrueOrderBySortOrderAsc());
    }

    /** 发布商品：落库为 DRAFT，还需调用 /items/{id}/submit 才进入审核 */
    @PostMapping("/items")
    public ApiResponse<?> create(Authentication a, @Valid @RequestBody ItemRequest r)
    {
        return ApiResponse.ok(service.create(a.getName(), r));
    }

    /** 卖家提交审核：仅本人、且仅草稿/被驳回的商品可提交，成功后状态变为待审核 */
    @PostMapping("/items/{id}/submit")
    public ApiResponse<?> submit(Authentication a, @PathVariable String id)
    {
        return ApiResponse.ok(service.submit(id, a.getName()));
    }

    /** 收藏商品（幂等：已收藏则不变） */
    @PostMapping("/items/{id}/favorite")
    public ApiResponse<?> fav(Authentication a, @PathVariable String id)
    {
        service.favorite(a.getName(), id);
        return ApiResponse.ok();
    }

    /** 取消收藏 */
    @DeleteMapping("/items/{id}/favorite")
    public ApiResponse<?> unfav(Authentication a, @PathVariable String id)
    {
        service.unfavorite(a.getName(), id);
        return ApiResponse.ok();
    }

    /** 当前登录用户的收藏列表 */
    @GetMapping("/me/favorites")
    public ApiResponse<?> favorites(Authentication a)
    {
        return ApiResponse.ok(service.favorites(a.getName()));
    }
}