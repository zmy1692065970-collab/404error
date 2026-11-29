package com.campus.trade.domain;

/** 处置记录状态。LIFTED 表示申诉改判撤销，EXPIRED 表示期限届满。 */
public enum SanctionStatus {
    ACTIVE,
    LIFTED,
    EXPIRED
}
