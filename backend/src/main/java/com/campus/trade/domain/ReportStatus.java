package com.campus.trade.domain;

/** SMRP-01 举报单状态。历史值 PENDING/DISMISSED/EFFECTIVE 继续有效。 */
public enum ReportStatus {
    PENDING("待受理"),
    VERIFYING("核实中"),
    DISMISSED("已驳回"),
    SANCTIONED("已处置"),
    APPEALING("申诉复核中"),
    EFFECTIVE("处置生效");

    private final String label;

    ReportStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
