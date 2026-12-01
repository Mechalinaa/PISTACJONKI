package pl.smartapp.backend.labels;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.labels.dto.LabelDto;

import java.util.List;

/**
 * GET /api/labels?lang=pl|en|uk - publiczny słownik etykiet (frontend pokazuje go także niezalogowanym).
 */
@RestController
@RequestMapping("/api/labels")
class LabelController {

    private final LabelService labelService;

    LabelController(LabelService labelService) {
        this.labelService = labelService;
    }

    @GetMapping
    List<LabelDto> list(@RequestParam(required = false) String lang) {
        return labelService.list(LabelLanguage.fromParam(lang));
    }
}
