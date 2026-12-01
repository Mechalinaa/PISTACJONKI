package pl.smartapp.backend.events;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Zapis enuma w bazie jako wartość z kontraktu ("muzyka"), a nie nazwa stałej ("MUZYKA").
 * Dzięki temu CHECK w migracji i dane w bazie wyglądają tak samo jak JSON.
 */
@Converter(autoApply = true)
class EventCategoryConverter implements AttributeConverter<EventCategory, String> {

    @Override
    public String convertToDatabaseColumn(EventCategory category) {
        return category == null ? null : category.value();
    }

    @Override
    public EventCategory convertToEntityAttribute(String value) {
        return value == null ? null : EventCategory.fromValue(value);
    }
}
