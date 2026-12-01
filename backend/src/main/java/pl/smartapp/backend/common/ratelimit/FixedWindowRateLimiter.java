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
 *
 * Ochrona pamięci (jeden klucz = jedno IP, a adresów może być bardzo dużo):
 *  - wygasłe okna sprzątamy najwyżej raz na {@link #CLEANUP_INTERVAL}, a nie przy każdym żądaniu
 *    (pełne przejście po mapie przy każdym żądaniu dawałoby O(n) na żądanie);
 *  - mapa ma twardy limit {@link #MAX_KEYS}; gdy jest pełna, nowe klucze dzielą jeden wspólny
 *    licznik {@link #OVERFLOW_KEY} - pamięć nie rośnie, a nowi klienci nadal mają (wspólny) limit.
 */
public class FixedWindowRateLimiter {

    static final int MAX_KEYS = 10_000;
    static final String OVERFLOW_KEY = "__overflow__";
    private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);

    /**
     * Wynik próby. {@code key} i {@code windowStart} pozwalają oddać zużyty slot ({@link #release}),
     * np. gdy usługa zewnętrzna zawiodła i użytkownik nic nie dostał.
     */
    public record Decision(boolean allowed, Duration retryAfter, String key, Instant windowStart) {
    }

    /** count może dojść do limit + 1 - to znaczy "ostatnie żądanie odrzucone"; dalej już nie rośnie. */
    private record Window(Instant start, int count) {
    }

    private final int limit;
    private final Duration window;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private volatile Instant lastCleanup = Instant.EPOCH;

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
        cleanupIfNeeded(now);
        String effectiveKey = windows.size() >= MAX_KEYS && !windows.containsKey(key) ? OVERFLOW_KEY : key;
        // compute jest atomowe dla klucza - dwa równoległe żądania nie przekroczą limitu.
        Window updated = windows.compute(effectiveKey, (k, current) -> {
            if (current == null || isExpired(current, now)) {
                return new Window(now, 1);
            }
            return new Window(current.start(), Math.min(current.count() + 1, limit + 1));
        });
        if (updated.count() <= limit) {
            return new Decision(true, Duration.ZERO, effectiveKey, updated.start());
        }
        return new Decision(false, Duration.between(now, updated.start().plus(window)), effectiveKey, updated.start());
    }

    /**
     * Oddaje slot zużyty przez udaną próbę (np. ElevenLabs nie odpowiedział). Działa tylko w tym samym oknie -
     * jeśli okno w międzyczasie się odnowiło, nie ma czego oddawać.
     */
    public void release(Decision decision) {
        if (decision == null || !decision.allowed()) {
            return;
        }
        windows.computeIfPresent(decision.key(), (k, current) -> {
            if (!current.start().equals(decision.windowStart()) || current.count() <= 0) {
                return current;
            }
            // count == limit + 1 oznacza "byli odrzuceni"; po oddaniu slotu wracamy do limit - 1 wolnego miejsca.
            int count = Math.min(current.count(), limit) - 1;
            return new Window(current.start(), count);
        });
    }

    private void cleanupIfNeeded(Instant now) {
        if (windows.size() < MAX_KEYS / 2 || now.isBefore(lastCleanup.plus(CLEANUP_INTERVAL))) {
            return;
        }
        lastCleanup = now;
        windows.values().removeIf(w -> isExpired(w, now));
    }

    private boolean isExpired(Window w, Instant now) {
        return !now.isBefore(w.start().plus(window));
    }
}
