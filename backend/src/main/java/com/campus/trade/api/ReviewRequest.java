package com.campus.trade.api;

import jakarta.validation.constraints.*;

/**
 * 评价请求体：被评价人、评分（1~5）、内容（可选）、是否匿名。
 */
public record ReviewRequest(@NotBlank String revieweeId, @Min(1) @Max(5) int rating, String content, boolean anonymous)
{
    
}