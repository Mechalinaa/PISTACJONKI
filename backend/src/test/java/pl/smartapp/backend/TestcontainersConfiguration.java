package pl.smartapp.backend;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pl.smartapp.backend.support.FakeGoogleIdTokenDecoder;
import pl.smartapp.backend.support.StubWeatherProvider;

/**
 * Testy integracyjne startują prawdziwego PostgreSQL w Dockerze (ta sama wersja co w compose.yaml).
 * @ServiceConnection sprawia, że Spring sam ustawia spring.datasource.* na adres tego kontenera.
 * Flyway wykonuje migracje, więc testujemy ten sam schemat co na produkcji.
 *
 * Dekoder ID tokenów Google jest podmieniony na fałszywy (@Primary) - testy nie łączą się z Google.
 * Pogoda (planner) też jest podmieniona - StubWeatherProvider, bez wywołań Open-Meteo.
 * Jest tutaj (a nie w osobnej konfiguracji), żeby wszystkie testy integracyjne dzieliły jeden kontekst Springa.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17"));
    }

    @Bean
    @Primary
    FakeGoogleIdTokenDecoder fakeGoogleIdTokenDecoder() {
        return new FakeGoogleIdTokenDecoder();
    }

    /** Pogoda bez sieci: testy nie wołają Open-Meteo, a planner dostaje prognozę tylko wtedy, gdy test ją ustawi. */
    @Bean
    @Primary
    StubWeatherProvider stubWeatherProvider() {
        return new StubWeatherProvider();
    }
}
