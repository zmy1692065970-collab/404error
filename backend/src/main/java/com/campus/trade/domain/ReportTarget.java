package com.campus.trade.domain;

/** 举报对象的类型。举报人身份只出现在内部核实界面。 */
public enum ReportTarget {
    ITEM("商品"),
    USER("用户");

    private final String label;

    ReportTarget(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
