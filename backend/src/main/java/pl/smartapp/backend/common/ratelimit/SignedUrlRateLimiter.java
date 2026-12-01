package pl.smartapp.backend.common.ratelimit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Ochrona kredytów ElevenLabs zamiast logowania: GET /api/elevenlabs/signed-url jest publiczny,
 * więc ograniczamy liczbę rozmów:
 *  - na adres IP (domyślnie 10 / godz.) - jedna osoba nie zużyje wszystkiego;
 *  - globalnie (domyślnie 300 / dobę) - twardy sufit kosztów.
 * Limity: app.ratelimit.signed-url.* w application.properties (zmienne SIGNED_URL_LIMIT_* w .env).
 *
 * IP bierzemy z request.getRemoteAddr(). Przy server.forward-headers-strategy=native Tomcat podstawia tam
 * adres z X-Forwarded-For TYLKO wtedy, gdy żądanie przyszło od zaufanego proxy (adresy prywatne/localhost:
 * tunel cloudflared, proxy hostingu) i bierze z nagłówka pierwszy adres od prawej, który nie jest zaufanym
 * proxy. Dopisanie przez klienta własnego "X-Forwarded-For: 1.2.3.4" nic więc nie daje - proxy dokleja
 * prawdziwy adres na końcu. Szczegóły i nadpisanie listy zaufanych proxy: application.properties.
 *
 * Sloty oddajemy, gdy rozmowa nie doszła do skutku (błąd ElevenLabs) - patrz {@link Permit#release()}.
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

    /** Zajęte sloty (IP + globalny). Jeśli wydanie adresu się nie uda, wołający oddaje je przez release(). */
    public final class Permit {
        private final FixedWindowRateLimiter.Decision ipSlot;
        private final FixedWindowRateLimiter.Decision globalSlot;
        private boolean released;

        private Permit(FixedWindowRateLimiter.Decision ipSlot, FixedWindowRateLimiter.Decision globalSlot) {
            this.ipSlot = ipSlot;
            this.globalSlot = globalSlot;
        }

        public synchronized void release() {
            if (released) {
                return;
            }
            released = true;
            perIp.release(ipSlot);
            global.release(globalSlot);
        }
    }

    /**
     * Rzuca 429, jeśli limit jest wyczerpany. Najpierw limit IP: odrzucone żądanie jednej osoby
     * nie zużywa puli globalnej. Gdy odmawia pula globalna, oddajemy już zajęty slot IP.
     */
    public Permit check(String clientIp) {
        FixedWindowRateLimiter.Decision ipDecision = perIp.tryAcquire(clientIp == null ? "unknown" : clientIp);
        if (!ipDecision.allowed()) {
            throw new RateLimitExceededException("RATE_LIMITED",
                    "Za dużo rozmów z agentem głosowym z tego adresu. Spróbuj ponownie później.",
                    ipDecision.retryAfter());
        }
        FixedWindowRateLimiter.Decision globalDecision = global.tryAcquire(GLOBAL_KEY);
        if (!globalDecision.allowed()) {
            perIp.release(ipDecision);
            throw new RateLimitExceededException("DAILY_LIMIT_REACHED",
                    "Dzienny limit rozmów z agentem głosowym został wyczerpany. Wyszukiwanie działa dalej bez głosu.",
                    globalDecision.retryAfter());
        }
        return new Permit(ipDecision, globalDecision);
    }
}
