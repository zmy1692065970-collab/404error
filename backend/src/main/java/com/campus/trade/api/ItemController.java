package com.campus.trade.api;

import com.campus.trade.domain.*;
import com.campus.trade.repo.CategoryRepository;
import com.campus.trade.service.ItemService;

import jakarta.validation.Valid;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import com.campus.trade.service.MarketSearch;

@RestController
@RequestMapping("/api")
public class ItemController {

    private final ItemService service;
    private final CategoryRepository categories;

    public ItemController(ItemService s, CategoryRepository c) {
        service = s;
        categories = c;
    }

    @GetMapping("/items")
    public ApiResponse<?> search(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "false") boolean exactTitle,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) ItemCondition condition,
            @RequestParam(required = false) DeliveryMethod delivery,
            @RequestParam(defaultValue = "newest") String sort,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        var filters = new MarketSearch(q, category, minPrice, maxPrice, condition, delivery, sort, exactTitle);
        // 未指定分页的旧客户端继续读取商品数组。
        if (page == null && pageSize == null) return ApiResponse.ok(service.search(filters));
        return ApiResponse.ok(service.searchPage(filters, page == null ? 1 : page, pageSize == null ? 10 : pageSize));
    }

    @GetMapping("/items/{id}")
    public ApiResponse<?> get(@PathVariable String id) {
        return ApiResponse.ok(service.get(id));
    }

    @GetMapping("/categories")
    public ApiResponse<?> categories() {
        return ApiResponse.ok(categories.findByActiveTrueOrderBySortOrderAsc());
    }

    @PostMapping("/items")
    public ApiResponse<?> create(Authentication a, @Valid @RequestBody ItemRequest r) {
        return ApiResponse.ok(service.create(a.getName(), r));
    }

    @PutMapping("/items/{id}")
    public ApiResponse<?> edit(
            Authentication actor,
            @PathVariable String id,
            @Valid @RequestBody ItemRequest request) {
        return ApiResponse.ok(service.edit(id, actor.getName(), request));
    }

    @PostMapping("/items/{id}/off-shelf")
    public ApiResponse<?> offShelf(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(service.offShelf(id, actor.getName()));
    }

    @PostMapping("/items/{id}/on-shelf")
    public ApiResponse<?> onShelf(Authentication actor, @PathVariable String id) {
        return ApiResponse.ok(service.onShelf(id, actor.getName()));
    }

    @PostMapping("/items/{id}/submit")
    public ApiResponse<?> submit(Authentication a, @PathVariable String id) {
        return ApiResponse.ok(service.submit(id, a.getName()));
    }

    @PostMapping("/items/{id}/favorite")
    public ApiResponse<?> fav(Authentication a, @PathVariable String id) {
        service.favorite(a.getName(), id);
        return ApiResponse.ok();
    }

    @DeleteMapping("/items/{id}/favorite")
    public ApiResponse<?> unfav(Authentication a, @PathVariable String id) {
        service.unfavorite(a.getName(), id);
        return ApiResponse.ok();
    }

    @PutMapping("/items/{id}/favorite")
    public ApiResponse<?> priceAlerts(Authentication a, @PathVariable String id, @RequestParam boolean enabled) {
        service.setPriceAlerts(a.getName(), id, enabled);
        return ApiResponse.ok();
    }

    @GetMapping("/me/items")
    public ApiResponse<?> mine(Authentication a) {
        return ApiResponse.ok(service.mine(a.getName()));
    }

    @GetMapping("/me/favorites")
    public ApiResponse<?> favorites(Authentication a) {
        return ApiResponse.ok(service.favorites(a.getName()));
    }
}
