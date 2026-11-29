package com.campus.trade.api;

/** 审核员核实建议：DISMISS 或 SANCTION，处置由管理员决定执行。 */
public record SuggestionRequest(String outcome, String sanctionType, String basisItems, String reason) {}
