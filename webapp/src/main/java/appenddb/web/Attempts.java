package appenddb.web;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Counts recent events per name, to slow down password guessing and mass sign-ups. Kept in memory,
 * so a restart forgets them, which is fine for one server.
 */
@Component
class Attempts {
    static final Duration WINDOW = Duration.ofMinutes(15);

    private record Count(int times, long since) {}

    private final Map<String, Count> counts = new HashMap<>();
    private final Clock clock = Clock.systemUTC();

    synchronized boolean reached(String name, int limit) {
        Count count = counts.get(name);
        return count != null && clock.millis() - count.since() < WINDOW.toMillis() && count.times() >= limit;
    }

    synchronized void add(String name) {
        long now = clock.millis();
        counts.values().removeIf(count -> now - count.since() >= WINDOW.toMillis()); // keeps the map small
        counts.merge(name, new Count(1, now), (old, one) -> new Count(old.times() + 1, old.since()));
    }

    synchronized void forget(String name) {
        counts.remove(name);
    }
}
