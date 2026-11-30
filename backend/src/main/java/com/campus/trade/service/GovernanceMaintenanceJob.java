package com.campus.trade.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 治理扫描：申诉期届满归档、处置期限届满恢复、补证到期转人工核实。
 * 三项均可在管理端手动触发（同一业务方法），保证日扫描与人工复核走同一判定逻辑。
 */
@Component
public class GovernanceMaintenanceJob {
    private final ReportService reports;

    public GovernanceMaintenanceJob(ReportService reports) {
        this.reports = reports;
    }

    @Scheduled(
            fixedDelayString = "${governance.sweep-interval-minutes:10}",
            initialDelay = 1,
            timeUnit = TimeUnit.MINUTES)
    public void sweep() {
        reports.closeAppealWindows();
        reports.expireSanctions();
        reports.returnExpiredEvidenceToQueue();
    }
}
