package pl.smartapp.backend.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.dto.AuthResponse;
import pl.smartapp.backend.auth.dto.GoogleLoginRequest;
import pl.smartapp.backend.auth.dto.LoginRequest;
import pl.smartapp.backend.auth.dto.RegisterRequest;

/** Publiczne endpointy logowania. Wylogowanie jest po stronie klienta (usunięcie tokenu). */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AuthService authService;

    AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/google")
    AuthResponse google(@Valid @RequestBody GoogleLoginRequest request) {
        return authService.google(request);
    }
}
