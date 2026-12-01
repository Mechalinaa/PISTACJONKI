package pl.smartapp.backend.common.ratelimit;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FixedWindowRateLimiterTest {

    /** Zegar, który test przesuwa ręcznie. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-01T12:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void allowsUpToLimitThenRejectsWithRetryAfterUntilWindowEnds() {
        MutableClock clock = new MutableClock();
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(3, Duration.ofHours(1), clock);

        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
        clock.advance(Duration.ofMinutes(10));
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();
        assertThat(limiter.tryAcquire("a").allowed()).isTrue();

        FixedWindowRateLimiter.Decision rejected = limiter.tryAcquire("a");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.retryAfter()).isEqualTo(Duration.ofMinutes(50));
        assertThat(limiter.tryAcquire("a").allowed()).isFalse(); // kolejne odrzucenia nie przedłużają okna

        assertThat(limiter.tryAcquire("b").allowed()).isTrue(); // inny klucz = osobny licznik

        clock.advance(Duration.ofMinutes(50));
        assertThat(limiter.tryAcquire("a").allowed()).isTrue(); // nowe okno
    }

    @Test
    void signedUrlLimiterChecksIpBeforeGlobalBudget() {
        MutableClock clock = new MutableClock();
        SignedUrlRateLimiter limiter = new SignedUrlRateLimiter(1, Duration.ofHours(1), 2, clock);

        limiter.check("1.1.1.1");
        // drugie żądanie z tego samego IP -> limit IP, pula globalna nietknięta
        assertThatThrownBy(() -> limiter.check("1.1.1.1"))
                .isInstanceOfSatisfying(RateLimitExceededException.class, e -> {
                    assertThat(e.getStatusCode().value()).isEqualTo(429);
                    assertThat(e.getHeaders().getFirst("Retry-After")).isEqualTo("3600");
                    assertThat(e.getBody().getProperties()).containsEntry("code", "RATE_LIMITED");
                });
        limiter.check("2.2.2.2");
        assertThatThrownBy(() -> limiter.check("3.3.3.3"))
                .isInstanceOfSatisfying(RateLimitExceededException.class, e ->
                        assertThat(e.getBody().getProperties()).containsEntry("code", "DAILY_LIMIT_REACHED"));
    }

    @Test
    void rejectsNonsenseConfiguration() {
        assertThatThrownBy(() -> new FixedWindowRateLimiter(0, Duration.ofHours(1), Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
