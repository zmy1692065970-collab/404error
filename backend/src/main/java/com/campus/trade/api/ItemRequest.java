package com.campus.trade.api;

import com.campus.trade.domain.DeliveryMethod;
import com.campus.trade.domain.ItemCondition;

import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** 草稿允许空字段，送审时才验证完整性。PUT 请求提交完整的编辑表单。 */
public record ItemRequest(
        String categoryId,
        @Size(max = 40) String title,
        @Size(max = 1000) String description,
        BigDecimal price,
        ItemCondition itemCondition,
        DeliveryMethod deliveryMethod) {}
