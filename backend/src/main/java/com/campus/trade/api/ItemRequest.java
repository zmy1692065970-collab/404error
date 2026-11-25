package com.campus.trade.api;

import com.campus.trade.domain.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/**
 * 发布商品请求体：分类、标题、描述、价格、成色、交付方式。
 * 价格限定 0.10~5000.00 元，标题 4~40 字，描述不超过 1000 字。
 */
public record ItemRequest(@NotBlank String categoryId, @NotBlank @Size(min = 4, max = 40) String title, @NotBlank @Size(max = 1000) String description, @DecimalMin("0.10") @DecimalMax("5000.00") BigDecimal price, @NotNull ItemCondition itemCondition, @NotNull DeliveryMethod deliveryMethod)
{
    
}