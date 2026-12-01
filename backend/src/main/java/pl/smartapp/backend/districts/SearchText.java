package pl.smartapp.backend.districts;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizacja tekstu do porównań "jak mówi człowiek": bez wielkości liter, polskich znaków,
 * myślników i podwójnych spacji. "Zaspa-Młyniec", "zaspa mlyniec" i "ZASPA  MŁYNIEC" dają ten sam klucz.
 * Używana przez słownik dzielnic i parser parametrów agenta (synonimy kategorii).
 */
public final class SearchText {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");

    private SearchText() {
    }

    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        // "ł" nie rozkłada się w NFD na "l" + znak diakrytyczny - trzeba ją zamienić ręcznie.
        String lower = text.toLowerCase(Locale.ROOT).replace('ł', 'l');
        String withoutMarks = MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
        return NON_ALNUM.matcher(withoutMarks).replaceAll(" ").trim();
    }

    /** Odległość edycyjna (Levenshtein) - do podpowiedzi "czy chodziło o...". */
    static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }
}
