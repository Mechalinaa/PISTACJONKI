package pl.smartapp.backend.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Jeden zegar dla całej aplikacji - serwisy biorą go z kontenera, więc testy mogą go podmienić. */
@Configuration
class TimeConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
