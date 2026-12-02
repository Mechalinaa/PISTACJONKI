package pl.smartapp.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token rozmowy z agentem głosowym: wiąże rozmowę ElevenLabs z zalogowanym użytkownikiem.
 *
 * Skąd: GET /api/elevenlabs/signed-url wydaje go TYLKO zalogowanemu (razem z signed URL).
 * Frontend przekazuje go do rozmowy jako zmienną dynamiczną "secret__user_token" – zmienne z prefiksem
 * secret__ ElevenLabs wstawia wyłącznie do nagłówków webhooków i NIE pokazuje modelowi. Webhooki
 * agenta wysyłają go w nagłówku X-Agent-Session (AgentSessionAuthenticationFilter).
 *
 * Dlaczego nie JWT użytkownika: token rozmowy jest losowy, krótko ważny (domyślnie 3 h) i działa tylko
 * na endpointach „Mój dzień” i planu dnia – nie daje dostępu do konta, profili ani grup.
 * Model językowy nie ma jak podać innego użytkownika: tożsamość pochodzi wyłącznie z tokenu.
 *
 * Przechowujemy tylko skrót SHA-256 tokenu, w pamięci jednej instancji (jak limiter signed URL):
 * restart backendu kończy powiązanie trwających rozmów – wtedy wystarczy zacząć nową rozmowę.
 */
@Component
public class AgentSessionTokens {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_TOKENS = 10_000;

    private final Map<String, Entry> tokens = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration ttl;

    private record Entry(UUID userId, Instant expiresAt) {
    }

    AgentSessionTokens(Clock clock, @Value("${app.agent-session.ttl:3h}") Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    /** Nowy token dla użytkownika. Zwracamy go raz – w pamięci zostaje tylko skrót. */
    public String issue(UUID userId) {
        Instant now = clock.instant();
        if (tokens.size() >= MAX_TOKENS) {
            tokens.values().removeIf(entry -> entry.expiresAt().isBefore(now));
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.put(hash(token), new Entry(userId, now.plus(ttl)));
        return token;
    }

    /** Id użytkownika dla ważnego tokenu; pusty wynik = nieznany albo wygasły. */
    public Optional<UUID> resolve(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String key = hash(token.strip());
        Entry entry = tokens.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (!entry.expiresAt().isAfter(clock.instant())) {
            tokens.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.userId());
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
