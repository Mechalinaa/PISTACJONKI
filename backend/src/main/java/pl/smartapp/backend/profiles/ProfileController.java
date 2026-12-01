package pl.smartapp.backend.profiles;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.labels.LabelLanguage;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto;
import pl.smartapp.backend.profiles.dto.CombinedProfileRequest;

/**
 * POST /api/profiles/combined?lang=pl|en|uk - profil połączony dla silnika rekomendacji i agenta głosowego.
 * POST (a nie GET), bo lista id może być długa i nie powinna trafiać do logów proxy w URL-u.
 */
@RestController
@RequestMapping("/api/profiles")
class ProfileController {

    private final CombinedProfileService combinedProfileService;

    ProfileController(CombinedProfileService combinedProfileService) {
        this.combinedProfileService = combinedProfileService;
    }

    @PostMapping("/combined")
    CombinedProfileDto combined(@AuthenticationPrincipal Jwt jwt,
                                @Valid @RequestBody CombinedProfileRequest request,
                                @RequestParam(required = false) String lang) {
        return combinedProfileService.combine(CurrentUser.id(jwt), request, LabelLanguage.fromParam(lang));
    }
}
