package com.campus.trade.domain;

/** DD-19 举报类型。 */
public enum ReportType {
    FALSE_INFO("虚假信息"),
    PROHIBITED_ITEM("违禁物品"),
    FRAUD("诈骗"),
    HARASSMENT("骚扰"),
    INFRINGEMENT("侵权");

    private final String label;

    ReportType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static ReportType parse(String value) {
        if (value == null) return null;
        for (ReportType type : values()) {
            if (type.name().equals(value) || type.label.equals(value)) return type;
        }
        return null;
    }
}
