package pl.smartapp.backend.common.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Najprostszy limiter: stałe okno liczone od pierwszego żądania danego klucza.
 * Pierwsze żądanie otwiera okno (np. 1 h), kolejne zwiększają licznik; po przekroczeniu limitu
 * odmawiamy do końca okna i mówimy, za ile czasu wrócić (Retry-After).
 *
 * Dlaczego bez biblioteki (Bucket4j, Resilience4j): jeden proces, dwa liczniki, hackathon.
 * Stan jest w pamięci, więc restart go zeruje, a przy kilku instancjach każda liczy osobno -
 * przy jednej instancji demo to wystarcza. Na produkcję: Redis albo limit na bramce (np. Cloudflare).
 */
public class FixedWindowRateLimiter {

    /** Powyżej tylu kluczy sprzątamy wygasłe okna, żeby mapa nie rosła bez końca (jeden klucz = jedno IP). */
    private static final int CLEANUP_THRESHOLD = 10_000;

    public record Decision(boolean allowed, Duration retryAfter) {
    }

    /** count może dojść do limit + 1 - to znaczy "ostatnie żądanie odrzucone"; dalej już nie rośnie. */
    private record Window(Instant start, int count) {
    }

    private final int limit;
    private final Duration window;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public FixedWindowRateLimiter(int limit, Duration window, Clock clock) {
        if (limit < 1 || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("limit musi być >= 1, a okno dodatnie");
        }
        this.limit = limit;
        this.window = window;
        this.clock = clock;
    }

    /** Zużywa jedno żądanie z puli klucza, jeśli jest dostępne. */
    public Decision tryAcquire(String key) {
        Instant now = clock.instant();
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> isExpired(w, now));
        }
        // compute jest atomowe dla klucza - dwa równoległe żądania nie przekroczą limitu.
        Window updated = windows.compute(key, (k, current) -> {
            if (current == null || isExpired(current, now)) {
                return new Window(now, 1);
            }
            return new Window(current.start(), Math.min(current.count() + 1, limit + 1));
        });
        if (updated.count() <= limit) {
            return new Decision(true, Duration.ZERO);
        }
        return new Decision(false, Duration.between(now, updated.start().plus(window)));
    }

    private boolean isExpired(Window w, Instant now) {
        return !now.isBefore(w.start().plus(window));
    }
}
