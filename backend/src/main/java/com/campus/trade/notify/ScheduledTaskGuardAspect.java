package com.campus.trade.notify;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 定时任务统一保护切面：给 <b>其他模块的</b> {@code @Scheduled} 方法加上防重入与执行留痕，
 * 不需要修改它们的源码（S3 的 {@code OrderMaintenanceJob} 等即自动覆盖）。
 *
 * <p>工作单元（run_key）= 分钟级时间窗：同一分钟内重复触发被判定为同一次执行而跳过，
 * 与 S5 自身任务使用的秒级/日级窗口共同满足 ADR-08「任务实现须幂等并支持补偿重跑」。</p>
 *
 * <p>边界：切面只对经过 Spring 代理的调用生效（调度器从容器取 Bean 调用，常规情况下经过代理）。
 * 若某个任务需要更强保证（例如必须跨入口互斥），应在方法体首行显式调用
 * {@link ScheduledTaskGuard#run}，S5 自身的三个任务即是这种做法。</p>
 */
@Aspect
@Component
public class ScheduledTaskGuardAspect
{
    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskGuardAspect.class);

    private final ScheduledTaskGuard guard;

    public ScheduledTaskGuardAspect(ScheduledTaskGuard guard)
    {
        this.guard = guard;
    }

    /**
     * 拦截所有 {@code @Scheduled} 方法，但排除 S5 自己的三个任务（它们已在方法体内显式调用保护器，
     * 若再被本切面按“分钟窗口”包一层，会被降频成每分钟只跑一次）。
     *
     * <p>注意：这里必须写 {@code !within(com.campus.trade.notify.*)} 而不是 {@code !within(com.campus.trade.notify..)} ——
     * 后者的类型模式只有包名前缀、没有类型段，AspectJ 会把整个表达式判定为不匹配（已用
     * {@code AspectJExpressionPointcut#matches} 实测确认）。</p>
     */
    @Around("execution(@org.springframework.scheduling.annotation.Scheduled * *(..)) && !within(com.campus.trade.notify.*)")
    public Object guardOtherScheduledTasks(ProceedingJoinPoint joinPoint) throws Throwable
    {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        String taskName = signature.getDeclaringType().getSimpleName() + "." + signature.getName();
        String runKey = "m" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"));
        ScheduledTaskGuard.TaskOutcome<Object> outcome = guard.run(taskName, runKey, () ->
        {
            try
            {
                return joinPoint.proceed();
            }
            catch (RuntimeException | Error ex)
            {
                throw ex;
            }
            catch (Throwable checked)
            {
                throw new IllegalStateException(checked.getMessage(), checked);
            }
        });
        if (outcome.skipped())
        {
            log.debug("定时任务跳过（防重入/已执行）：task={} runKey={} reason={}", taskName, runKey, outcome.message());
            return null;
        }
        return outcome.result();
    }
}
