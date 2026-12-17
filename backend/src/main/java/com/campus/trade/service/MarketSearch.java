package com.campus.trade.service;

import com.campus.trade.api.BusinessError;
import com.campus.trade.domain.*;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Locale;

/** 仅将实际选择的筛选条件加入 SQL，未填写的上下限由数据库自然忽略。 */
public record MarketSearch(String keyword, String category, BigDecimal minPrice, BigDecimal maxPrice,
                           ItemCondition condition, DeliveryMethod delivery, String sort, boolean exactTitle) {
    public MarketSearch(String keyword, String category, BigDecimal minPrice, BigDecimal maxPrice,
                        ItemCondition condition, DeliveryMethod delivery, String sort) {
        this(keyword, category, minPrice, maxPrice, condition, delivery, sort, false);
    }
    public Specification<Item> listedItems() {
        if ((minPrice != null && minPrice.signum() < 0) || (maxPrice != null && maxPrice.signum() < 0))
            throw BusinessError.input("价格不能为负数");
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0)
            throw BusinessError.input("最低价不能高于最高价");
        return (item, query, cb) -> {
            var filters = new ArrayList<Predicate>();
            filters.add(cb.equal(item.get("status"), ItemStatus.LISTED));
            if (exactTitle && keyword != null && !keyword.isBlank()) {
                filters.add(cb.equal(cb.lower(item.get("title")), keyword.strip().toLowerCase(Locale.ROOT)));
            } else if (keyword != null && !keyword.isBlank()) {
                String literal = keyword.strip().toLowerCase(Locale.ROOT)
                        .replace("!", "!!").replace("%", "!%").replace("_", "!_");
                String pattern = "%" + literal + "%";
                filters.add(cb.or(cb.like(cb.lower(item.get("title")), pattern, '!'),
                                  cb.like(cb.lower(item.get("description")), pattern, '!')));
            }
            if (category != null && !category.isBlank()) filters.add(cb.equal(item.get("categoryId"), category));
            if (minPrice != null) filters.add(cb.ge(item.get("price"), minPrice));
            if (maxPrice != null) filters.add(cb.le(item.get("price"), maxPrice));
            if (condition != null) filters.add(cb.equal(item.get("itemCondition"), condition));
            if (delivery != null) filters.add(cb.equal(item.get("deliveryMethod"), delivery));
            var first = switch (sort) {
                case "priceAsc" -> cb.asc(item.get("price"));
                case "priceDesc" -> cb.desc(item.get("price"));
                case "newest" -> cb.desc(cb.<LocalDateTime>coalesce().value(item.get("listedAt")).value(item.get("createdAt")));
                default -> throw BusinessError.input("排序方式无效");
            };
            query.orderBy(first, cb.asc(item.get("id")));
            return cb.and(filters.toArray(Predicate[]::new));
        };
    }
}
