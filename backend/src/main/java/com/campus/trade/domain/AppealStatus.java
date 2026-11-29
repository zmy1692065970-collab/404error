package com.campus.trade.domain;

/** 申诉复核结果：维持原处置或改判撤销/减轻。 */
public enum AppealStatus {
    PENDING("待复核"),
    UPHELD("维持原处置"),
    REVERSED("改判撤销");

    private final String label;

    AppealStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
