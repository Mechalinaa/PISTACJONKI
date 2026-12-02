package pl.smartapp.backend.i18n;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * POST /api/translations 🔒 – tłumaczenie tekstów DO WYŚWIETLENIA w języku z Accept-Language.
 *
 * Po co osobny endpoint: plan dnia (GET/PUT /api/day-plans) jest edytowany i odsyłany przez frontend.
 * Gdyby GET zwracał przetłumaczone tytuły, PUT zapisałby je w bazie – a danych źródłowych nie zmieniamy.
 * Dlatego plan wraca w oryginale, a frontend tłumaczy wyłącznie to, co pokazuje (summary, opisy, punkty
 * typu posiłek/przerwa). Nazwy własne zostają w oryginale (zasada tłumacza).
 *
 * Body: {"texts": ["…", …]} (max 50, każdy max 8000 znaków). Odpowiedź: {"translations": […]} w tej samej
 * kolejności; tekst bez tłumaczenia (PL, brak klucza API, błąd) wraca bez zmian.
 * Tylko dla zalogowanych – każde wywołanie może kosztować wywołanie modelu.
 */
@RestController
@RequestMapping("/api/translations")
class TranslationController {

    record TranslateRequest(@NotNull @Size(max = 50) List<@Size(max = TranslationService.MAX_TEXT_LENGTH) String> texts) {
    }

    record TranslateResponse(String language, List<String> translations) {
    }

    private final TranslationService translations;

    TranslationController(TranslationService translations) {
        this.translations = translations;
    }

    @PostMapping
    TranslateResponse translate(@Valid @RequestBody TranslateRequest request) {
        ContentLanguage language = ContentLanguage.current();
        Map<String, String> found = translations.translate(request.texts(), language);
        List<String> result = request.texts().stream().map(text -> text == null ? null : found.getOrDefault(text, text)).toList();
        return new TranslateResponse(language.code(), result);
    }
}
