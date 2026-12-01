package pl.smartapp.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * Sprawdza, czy cały kontekst Springa startuje: Flyway + walidacja encji względem schematu (ddl-auto=validate).
 * Te same adnotacje co w innych testach integracyjnych = Spring użyje jednego, zbuforowanego kontekstu.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BackendApplicationTests {

    @Test
    void contextLoads() {
    }
}
