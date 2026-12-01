package pl.smartapp.backend.events;

import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import pl.smartapp.backend.events.dto.EventFilter.AudienceGroup;

/**
 * Uczy Spring MVC zamieniać parametry zapytania na nasze enumy:
 * "muzyka" -> EventCategory.MUZYKA, "seniorzy" -> AudienceGroup.SENIORZY.
 * Domyślny konwerter Springa wymaga dokładnej nazwy stałej ("MUZYKA"), a kontrakt używa małych liter.
 * Listy po przecinku (category=muzyka,teatr) Spring dzieli sam i woła konwerter dla każdego elementu.
 */
@Configuration
class EventWebConfig implements WebMvcConfigurer {

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(String.class, EventCategory.class, EventCategory::fromValue);
        registry.addConverter(String.class, AudienceGroup.class, AudienceGroup::fromValue);
    }
}
