package appenddb;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(60) // a deadlock should fail the test, not hang it
public class ConcurrencyTest {

    private static final int THREADS = 8;
    private static final int REPEATS = 10;

    @TempDir
    Path dir;

    private Path log() {
        return dir.resolve("test.log");
    }

    /** Starts all the tasks at the same moment and rethrows the first failure. */
    private static <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdown();
        }
    }

    @RepeatedTest(REPEATS)
    void readsWritesDeletesAndCompactionTogether() throws Exception {
        Map<String, String> expected = new HashMap<>();
        try (AppendDB db = new AppendDB(log())) {
            // These never change, so every read of them has exactly one right answer.
            for (int i = 0; i < 20; i++) {
                db.set("fixed" + i, "value-" + i + "-" + "x".repeat(i));
                expected.put("fixed" + i, "value-" + i + "-" + "x".repeat(i));
            }

            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < THREADS; t++) {
                String own = "own" + t;
                tasks.add(() -> {
                    for (int i = 0; i < 30; i++) {
                        db.set(own, own + ":" + i);
                        assertEquals(own + ":" + i, db.get(own));
                        db.set("temp-" + own, "t");
                        assertTrue(db.delete("temp-" + own));
                    }
                    return null;
                });
                tasks.add(() -> {
                    for (int i = 0; i < 600; i++) {
                        int n = i % 20;
                        assertEquals("value-" + n + "-" + "x".repeat(n), db.get("fixed" + n));
                    }
                    return null;
                });
                expected.put(own, own + ":29");
            }
            tasks.add(() -> {
                for (int i = 0; i < 10; i++) {
                    db.compact();
                }
                return null;
            });

            runTogether(tasks);
            expected.forEach((key, value) -> assertEquals(value, db.get(key), key));
        }

        // The log itself must be whole, not only the index in memory.
        try (AppendDB db = new AppendDB(log())) {
            assertEquals(0, db.discardedBytes());
            expected.forEach((key, value) -> assertEquals(value, db.get(key), key));
            for (int t = 0; t < THREADS; t++) {
                assertNull(db.get("temp-own" + t));
            }
        }
    }

    @RepeatedTest(REPEATS)
    void onlyOneThreadDeletesAKey() throws Exception {
        try (AppendDB db = new AppendDB(log())) {
            for (int round = 0; round < 20; round++) {
                db.set("k", "v");
                List<Callable<Boolean>> tasks = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    tasks.add(() -> db.delete("k"));
                }
                assertEquals(1, runTogether(tasks).stream().filter(deleted -> deleted).count());
            }
        }
    }
}
