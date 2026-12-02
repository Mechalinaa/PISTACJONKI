package pl.smartapp.backend.auth;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.auth.dto.AuthResponse;
import pl.smartapp.backend.auth.dto.GoogleLoginRequest;
import pl.smartapp.backend.auth.dto.LoginRequest;
import pl.smartapp.backend.auth.dto.RegisterRequest;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.profiles.AccountService;
import pl.smartapp.backend.profiles.ProfileService;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/**
 * Rejestracja i logowanie. Oba sposoby (email+hasło, Google) kończą się wydaniem tego samego JWT backendu.
 *
 * Do logów trafiają wyłącznie id kont - nigdy emaile, hasła ani tokeny.
 */
@Slf4j
@Service
public class AuthService {

    /** Ten sam komunikat dla złego hasła, nieznanego emaila i konta bez hasła - nie zdradzamy, czy email istnieje. */
    static final String BAD_CREDENTIALS = "Nieprawidłowy email lub hasło";
    private static final int BCRYPT_MAX_BYTES = 72;

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final GoogleIdTokenDecoder googleDecoder;
    private final ProfileService profileService;
    private final AccountService accountService;
    /** Hash "na pusto" - sprawdzamy go przy nieznanym emailu, żeby czas odpowiedzi nie zdradzał, że konta nie ma. */
    private final String dummyHash;

    AuthService(AppUserRepository users, PasswordEncoder passwordEncoder, TokenService tokenService,
                GoogleIdTokenDecoder googleDecoder, ProfileService profileService, AccountService accountService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.googleDecoder = googleDecoder;
        this.profileService = profileService;
        this.accountService = accountService;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw ApiException.badRequest("PASSWORD_TOO_LONG", "Hasło jest za długie (maks. 72 bajty).");
        }
        String email = normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw ApiException.conflict("EMAIL_TAKEN", "Konto z tym adresem email już istnieje. Zaloguj się.");
        }
        AppUser user = new AppUser(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        users.saveAndFlush(user); // flush: ewentualny wyścig na unikalnym emailu kończy się tu 409, nie później
        profileService.createSelfProfile(user.getId(), request.displayName().trim());
        log.info("Zarejestrowano konto {}", user.getId());
        return respond(user.getId());
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        AppUser user = users.findByEmail(normalizeEmail(request.email())).orElse(null);
        String hash = user != null && user.getPasswordHash() != null ? user.getPasswordHash() : dummyHash;
        boolean matches = passwordEncoder.matches(request.password(), hash);
        if (user == null || user.getPasswordHash() == null || !matches) {
            throw ApiException.unauthorized("BAD_CREDENTIALS", BAD_CREDENTIALS);
        }
        // Dopiero po poprawnym haśle: status konta zna tylko ktoś, kto zna hasło - nie da się nim sondować emaili.
        requireActive(user);
        return respond(user.getId());
    }

    /**
     * Logowanie Google:
     *  1. konto z tym google_sub -> logujemy;
     *  2. konto z tym samym emailem (Google potwierdził email_verified) -> łączymy konta;
     *  3. w przeciwnym razie -> nowe konto bez hasła + pusty profil własny.
     */
    @Transactional
    public AuthResponse google(GoogleLoginRequest request) {
        Jwt idToken;
        try {
            idToken = googleDecoder.decode(request.idToken());
        } catch (JwtException e) {
            throw ApiException.unauthorized("INVALID_GOOGLE_TOKEN", "Nieprawidłowy lub wygasły token Google.");
        }
        String sub = idToken.getSubject();
        String rawEmail = idToken.getClaimAsString("email");
        if (sub == null || rawEmail == null || rawEmail.isBlank()
                || !Boolean.TRUE.equals(idToken.getClaimAsBoolean("email_verified"))) {
            throw ApiException.unauthorized("GOOGLE_EMAIL_NOT_VERIFIED",
                    "Konto Google nie ma potwierdzonego adresu email.");
        }
        String email = normalizeEmail(rawEmail);

        AppUser bySub = users.findByGoogleSub(sub).orElse(null);
        if (bySub != null) {
            requireActive(bySub);
            return respond(bySub.getId());
        }

        AppUser byEmail = users.findByEmail(email).orElse(null);
        if (byEmail != null) {
            requireActive(byEmail);
            if (byEmail.getGoogleSub() != null) {
                // Email przypisany do innego konta Google (np. zmiana adresu w Google) - nie nadpisujemy po cichu.
                throw ApiException.conflict("GOOGLE_ACCOUNT_MISMATCH",
                        "Ten adres email jest już połączony z innym kontem Google.");
            }
            byEmail.setGoogleSub(sub);
            if (!byEmail.isEmailVerified() && byEmail.getPasswordHash() != null) {
                // Ochrona przed "przejęciem przed rejestracją": ktoś mógł założyć konto na cudzy email z własnym hasłem.
                // Skoro nie weryfikujemy emaili, hasło ustawione przez niezweryfikowaną osobę unieważniamy.
                byEmail.setPasswordHash(null);
            }
            byEmail.setEmailVerified(true);
            log.info("Połączono konto {} z Google", byEmail.getId());
            return respond(byEmail.getId());
        }

        AppUser user = new AppUser(email);
        user.setGoogleSub(sub);
        user.setEmailVerified(true);
        users.saveAndFlush(user);
        profileService.createSelfProfile(user.getId(), displayNameFrom(idToken, email));
        log.info("Utworzono konto {} przez Google", user.getId());
        return respond(user.getId());
    }

    /** 403, a nie 401: dane logowania są poprawne, ale konto jest zablokowane - ponowne logowanie nic nie da. */
    private static void requireActive(AppUser user) {
        if (!user.isActive()) {
            log.info("Odrzucono logowanie do zablokowanego konta {}", user.getId());
            throw ApiException.of(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED",
                    "Konto jest nieaktywne. Skontaktuj się z administratorem.");
        }
    }

    private AuthResponse respond(UUID userId) {
        TokenService.IssuedToken token = tokenService.issue(userId);
        return new AuthResponse(token.value(), "Bearer", token.expiresAt(), accountService.me(userId));
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String displayNameFrom(Jwt idToken, String email) {
        String name = idToken.getClaimAsString("given_name");
        if (name == null || name.isBlank()) {
            name = idToken.getClaimAsString("name");
        }
        if (name == null || name.isBlank()) {
            name = email.substring(0, email.indexOf('@'));
        }
        name = name.trim();
        return name.length() > 100 ? name.substring(0, 100) : name;
    }
}
