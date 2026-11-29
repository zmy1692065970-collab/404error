package com.campus.trade.notify;

/**
 * 定时任务一次执行的留痕状态，对应架构 ADR-08「定时任务：统一调度 + 幂等补偿」。
 *
 * <pre>
 * RUNNING    本次执行已占位、尚未结束（同一 runKey 再次进入视为重入，直接跳过）
 * SUCCEEDED  执行成功（同一 runKey 再次进入视为重复执行，直接跳过，保证幂等）
 * FAILED     执行抛异常；保留记录，下一次同 runKey 进入即为「补偿重跑」
 * SKIPPED    并发重入或被拒（已在执行中 / 已成功过）
 * </pre>
 */
public enum TaskRunStatus
{
    RUNNING, SUCCEEDED, FAILED, SKIPPED
}
