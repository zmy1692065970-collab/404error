package com.campus.trade.notify;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 通知通道故障注入闸门：用于验证 QA-11（失败恢复）与 TC-通知-02
 * 「通道不可用时主业务仍成功、事件进入待补发队列、可补发成功」。
 *
 * <p>两种注入方式：</p>
 * <ul>
 *   <li>{@link #injectFailure(int)}：全局注入，接下来 N 次投递失败（管理端自检接口用它演示）；</li>
 *   <li>{@link #injectFailureFor(String, int)}：按事件类型注入，只有该类型的事件投递才会失败。
 *       测试用它把“注入的失败”精确绑到自己的事件上，不会被后台补发任务的其他事件消耗掉。</li>
 * </ul>
 *
 * <p>之所以做成可注入开关而不是 Mockito 打桩：本项目的 surefire 显式排除了 mockito
 * （见 pom 注释），测试必须用真实 Bean + 开关来制造故障。</p>
 */
@Component
public class NotificationChannelGate
{
    /** 剩余需要注入失败的投递次数（全局） */
    private final AtomicInteger injectedFailures = new AtomicInteger();

    /** 按事件类型分别计数的注入次数 */
    private final Map<String, AtomicInteger> injectedByType = new ConcurrentHashMap<>();

    /** 注入接下来 times 次投递失败（全局） */
    public void injectFailure(int times)
    {
        injectedFailures.set(Math.max(0, times));
    }

    /** 注入接下来 times 次“该事件类型”的投递失败 */
    public void injectFailureFor(String eventType, int times)
    {
        injectedByType.computeIfAbsent(eventType, key -> new AtomicInteger()).set(Math.max(0, times));
    }

    /** 清空注入，恢复正常通道 */
    public void reset()
    {
        injectedFailures.set(0);
        injectedByType.clear();
    }

    /** 当前剩余全局注入次数（测试断言用） */
    public int remainingInjections()
    {
        return injectedFailures.get();
    }

    /** 某事件类型剩余的注入次数 */
    public int remainingInjections(String eventType)
    {
        AtomicInteger counter = injectedByType.get(eventType);
        return counter == null ? 0 : counter.get();
    }

    /**
     * 投递前置检查：命中注入则抛异常，由 {@link NotificationDispatcher} 记为一次失败并安排补发。
     */
    void assertDeliverable(OutboxEvent event)
    {
        int globalBefore = injectedFailures.getAndUpdate(n -> n > 0 ? n - 1 : 0);
        if (globalBefore > 0)
            throw new NotificationChannelException("NOTIFY_FAIL: 通知通道不可用（全局故障注入）event=" + event.getEventType());
        AtomicInteger counter = injectedByType.get(event.getEventType());
        if (counter != null && counter.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0)
            throw new NotificationChannelException("NOTIFY_FAIL: 通知通道不可用（故障注入）event=" + event.getEventType());
    }
}
