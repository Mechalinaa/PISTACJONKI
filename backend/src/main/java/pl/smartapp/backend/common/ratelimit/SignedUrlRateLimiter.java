package pl.smartapp.backend.common.ratelimit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Ochrona kredytów ElevenLabs zamiast logowania: GET /api/elevenlabs/signed-url jest publiczny,
 * więc ograniczamy liczbę rozmów:
 *  - na adres IP (domyślnie 10 / godz.) - jedna osoba nie zużyje wszystkiego;
 *  - globalnie (domyślnie 300 / dobę) - twardy sufit kosztów, nawet gdy ktoś zmienia IP.
 * Limity: app.ratelimit.signed-url.* w application.properties (zmienne SIGNED_URL_LIMIT_* w .env).
 *
 * IP bierzemy z request.getRemoteAddr(). Przy server.forward-headers-strategy=framework Spring
 * podstawia tam adres z X-Forwarded-For / Forwarded (tunel, proxy hostingu). Ten nagłówek da się
 * podrobić, więc limit per IP można obejść - dlatego jest jeszcze limit globalny, który chroni budżet
 * niezależnie od nagłówków. Na hackathon to akceptowalne; na produkcji ufalibyśmy tylko nagłówkom
 * od znanego proxy (lista zaufanych adresów) albo limitowali na bramce.
 *
 * Kluczem jest samo IP w pamięci procesu - nie trafia do logów ani do bazy.
 */
@Component
public class SignedUrlRateLimiter {

    private static final String GLOBAL_KEY = "global";

    private final FixedWindowRateLimiter perIp;
    private final FixedWindowRateLimiter global;

    public SignedUrlRateLimiter(@Value("${app.ratelimit.signed-url.per-ip}") int perIpLimit,
                                @Value("${app.ratelimit.signed-url.per-ip-window}") Duration perIpWindow,
                                @Value("${app.ratelimit.signed-url.global-per-day}") int globalPerDay,
                                Clock clock) {
        this.perIp = new FixedWindowRateLimiter(perIpLimit, perIpWindow, clock);
        this.global = new FixedWindowRateLimiter(globalPerDay, Duration.ofDays(1), clock);
    }

    /**
     * Rzuca 429, jeśli limit jest wyczerpany. Najpierw limit IP: odrzucone żądanie jednej osoby
     * nie zużywa puli globalnej.
     */
    public void check(String clientIp) {
        FixedWindowRateLimiter.Decision ipDecision = perIp.tryAcquire(clientIp == null ? "unknown" : clientIp);
        if (!ipDecision.allowed()) {
            throw new RateLimitExceededException("RATE_LIMITED",
                    "Za dużo rozmów z agentem głosowym z tego adresu. Spróbuj ponownie później.",
                    ipDecision.retryAfter());
        }
        FixedWindowRateLimiter.Decision globalDecision = global.tryAcquire(GLOBAL_KEY);
        if (!globalDecision.allowed()) {
            throw new RateLimitExceededException("DAILY_LIMIT_REACHED",
                    "Dzienny limit rozmów z agentem głosowym został wyczerpany. Wyszukiwanie działa dalej bez głosu.",
                    globalDecision.retryAfter());
        }
    }
}
