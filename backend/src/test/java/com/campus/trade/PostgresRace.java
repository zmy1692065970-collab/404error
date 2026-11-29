package com.campus.trade;

import com.campus.trade.api.BusinessError;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 每个参与者先占用真实数据库连接并到达屏障，再同时执行正常业务方法。 */
final class PostgresRace {
    record Attempt(String action, Supplier<String> run) {}
    record Result(String action, int connection, String outcome, Instant started) {}

    static List<Result> run(String scenario, int round, List<Attempt> attempts, JdbcTemplate db,
                            PlatformTransactionManager manager) throws Exception {
        var barrier = new CyclicBarrier(attempts.size());
        var pool = Executors.newFixedThreadPool(attempts.size());
        try {
            List<Future<Result>> futures = new ArrayList<>();
            for (var attempt : attempts) futures.add(pool.submit(() -> {
                int[] pid = new int[1];
                Instant started = Instant.now();
                String outcome;
                try {
                    outcome = new TransactionTemplate(manager).execute(status -> {
                        pid[0] = db.queryForObject("SELECT pg_backend_pid()", Integer.class);
                        try { barrier.await(20, TimeUnit.SECONDS); }
                        catch (Exception failure) { throw new IllegalStateException("事务未能同时就绪", failure); }
                        return attempt.run().get();
                    });
                } catch (BusinessError expectedConflict) {
                    outcome = expectedConflict.code;
                }
                return new Result(attempt.action(), pid[0], outcome, started);
            }));
            List<Result> results = new ArrayList<>();
            for (var future : futures) results.add(future.get(40, TimeUnit.SECONDS));
            assertEquals(5, results.stream().map(Result::connection).distinct().count());
            Path dir = Path.of(System.getProperty("campus.evidence.dir", "target/concurrency"));
            Files.createDirectories(dir);
            List<String> lines = results.stream().map(r -> String.join("\t", r.started().toString(),
                    Integer.toString(round), r.action(), Integer.toString(r.connection()), r.outcome())).toList();
            Files.write(dir.resolve(scenario + ".tsv"), lines, StandardOpenOption.CREATE,
                    round == 1 ? StandardOpenOption.TRUNCATE_EXISTING : StandardOpenOption.APPEND);
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
