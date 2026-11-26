package com.campus.trade.domain;

/** DD-22 处置类型；等级与 BR-13 的四级处置一一对应。 */
public enum SanctionType {
    WARNING("警告", 1),
    ITEM_DELIST("下架商品", 2),
    RESTRICT_POSTING("限制发布与咨询", 3),
    BAN("封禁账号", 4);

    private final String label;
    private final int level;

    SanctionType(String label, int level) {
        this.label = label;
        this.level = level;
    }

    public String label() {
        return label;
    }

    public int level() {
        return level;
    }

    public static SanctionType parse(String value) {
        if (value == null) return null;
        for (SanctionType type : values()) {
            if (type.name().equals(value) || type.label.equals(value)) return type;
        }
        return null;
    }
}
