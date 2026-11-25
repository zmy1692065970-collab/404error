package com.campus.trade.domain;

/**
 * 账号状态：ACTIVE=正常；RESTRICTED=受限（仍可登录，但交易行为被限制）；BANNED=封禁，不可登录。
 */
public enum AccountStatus
{
    ACTIVE, RESTRICTED, BANNED
}