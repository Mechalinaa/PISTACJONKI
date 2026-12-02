package pl.smartapp.backend.ai.elevenlabs;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.AgentSessionTokens;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.common.ratelimit.SignedUrlRateLimiter;

/**
 * GET /api/elevenlabs/signed-url - jednorazowy adres do rozmowy z agentem głosowym.
 *
 * Endpoint jest PUBLICZNY: pierwszą propozycję trzeba dostać bez zakładania konta (regulamin).
 * Kredyty ElevenLabs chroni limiter (SignedUrlRateLimiter: na IP + dzienny globalny, 429 z Retry-After).
 * Zalogowany użytkownik może wołać endpoint z tokenem - wtedy logujemy jego id; anonimowy to "anonim".
 * Nie logujemy IP, tokenu ani wydanego adresu.
 *
 * Frontend: const { signedUrl } = await api.get(...); conversation.startSession({ signedUrl }).
 * Adres jest jednorazowy i krótko ważny - pobieramy nowy przed każdą rozmową.
 */
@Slf4j
@RestController
@RequestMapping("/api/elevenlabs")
class ElevenLabsController {

    private final ElevenLabsClient client;
    private final SignedUrlRateLimiter rateLimiter;
    private final AgentSessionTokens agentSessions;

    ElevenLabsController(ElevenLabsClient client, SignedUrlRateLimiter rateLimiter, AgentSessionTokens agentSessions) {
        this.client = client;
        this.rateLimiter = rateLimiter;
        this.agentSessions = agentSessions;
    }

    /**
     * @param userToken token rozmowy (AgentSessionTokens) – tylko dla zalogowanego, gość dostaje null.
     *                  Frontend przekazuje go do rozmowy jako zmienną dynamiczną secret__user_token
     *                  (model go nie widzi; trafia tylko do nagłówka X-Agent-Session webhooków).
     */
    record SignedUrlDto(String signedUrl, String userToken) {
    }

    @GetMapping("/signed-url")
    ResponseEntity<SignedUrlDto> signedUrl(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        // getRemoteAddr() uwzględnia X-Forwarded-For tylko od zaufanego proxy (server.forward-headers-strategy=native).
        SignedUrlRateLimiter.Permit permit = rateLimiter.check(request.getRemoteAddr());
        String signedUrl;
        try {
            signedUrl = client.getSignedUrl();
        } catch (RuntimeException e) {
            // Błąd/timeout ElevenLabs: rozmowa się nie zaczęła, więc nie zabieramy użytkownikowi limitu.
            permit.release();
            throw e;
        }
        String who = jwt == null ? "anonim" : CurrentUser.id(jwt).toString();
        log.info("Wydano signed URL ElevenLabs dla użytkownika {}", who); // samo id, bez adresu, tokenu i IP
        String userToken = jwt == null ? null : agentSessions.issue(CurrentUser.id(jwt));
        // no-store: przeglądarka ani proxy nie mogą zapamiętać jednorazowego adresu ani tokenu rozmowy.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new SignedUrlDto(signedUrl, userToken));
    }
}
