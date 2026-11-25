package com.campus.trade.domain;

/**
 * 商品成色，与前端 "全新 / 9成新 / 8成新 / 有明显使用痕迹" 一一对应（见前端 client.js 的 conditionMap）。
 */
public enum ItemCondition
{
    BRAND_NEW, LIKE_NEW, LIGHTLY_USED, HEAVILY_USED
}