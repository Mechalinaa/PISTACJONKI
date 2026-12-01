package pl.smartapp.backend;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Testy integracyjne startują prawdziwego PostgreSQL w Dockerze (ta sama wersja co w compose.yaml).
 * @ServiceConnection sprawia, że Spring sam ustawia spring.datasource.* na adres tego kontenera.
 * Flyway wykonuje migracje, więc testujemy ten sam schemat co na produkcji.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17"));
    }
}
