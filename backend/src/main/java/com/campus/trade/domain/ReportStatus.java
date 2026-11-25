package com.campus.trade.domain;

/**
 * 举报处理状态：PENDING=待处理；EFFECTIVE=举报成立（商品可能被冻结）；DISMISSED=举报被驳回。
 */
public enum ReportStatus
{
    PENDING, DISMISSED, EFFECTIVE
}