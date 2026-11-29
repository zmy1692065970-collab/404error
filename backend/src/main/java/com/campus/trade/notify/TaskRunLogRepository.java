package com.campus.trade.notify;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** 定时任务执行留痕数据访问（S5），支撑防重入、幂等与补偿重跑。 */
public interface TaskRunLogRepository extends JpaRepository<TaskRunLog, String>
{
    /** 幂等/防重入的核心查询：(任务名, 工作单元) 唯一 */
    Optional<TaskRunLog> findByTaskNameAndRunKey(String taskName, String runKey);

    /** 管理端查看最近任务执行留痕 */
    List<TaskRunLog> findTop100ByOrderByStartedAtDesc();

    /** 某个任务的执行历史 */
    List<TaskRunLog> findTop50ByTaskNameOrderByStartedAtDesc(String taskName);

    long countByStatus(TaskRunStatus status);
}
