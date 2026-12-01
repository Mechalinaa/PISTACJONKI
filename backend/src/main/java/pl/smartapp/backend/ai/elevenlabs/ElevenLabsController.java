package pl.smartapp.backend.ai.elevenlabs;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;

/**
 * GET /api/elevenlabs/signed-url - jednorazowy adres do rozmowy z agentem głosowym.
 * Wymaga zalogowania (SecurityConfig), żeby nikt anonimowy nie zużywał naszych kredytów ElevenLabs.
 *
 * Frontend: const { signedUrl } = await api.get(...); conversation.startSession({ signedUrl }).
 * Adres jest jednorazowy i krótko ważny - pobieramy nowy przed każdą rozmową.
 */
@Slf4j
@RestController
@RequestMapping("/api/elevenlabs")
class ElevenLabsController {

    private final ElevenLabsClient client;

    ElevenLabsController(ElevenLabsClient client) {
        this.client = client;
    }

    record SignedUrlDto(String signedUrl) {
    }

    @GetMapping("/signed-url")
    ResponseEntity<SignedUrlDto> signedUrl(@AuthenticationPrincipal Jwt jwt) {
        String signedUrl = client.getSignedUrl();
        log.info("Wydano signed URL ElevenLabs dla użytkownika {}", CurrentUser.id(jwt)); // samo id, bez adresu
        // no-store: przeglądarka ani proxy nie mogą zapamiętać jednorazowego adresu.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new SignedUrlDto(signedUrl));
    }
}
