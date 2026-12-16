package local.proskurnin.preview;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keep the title sent to TMDB separate from the user's full recommendation prompt. */
final class MovieQuery {
    private static final Pattern YEAR = Pattern.compile("^(.+?)\\s+\\(?((?:19|20)\\d{2})\\)?(?: года)?$");
    private static final Pattern PART = Pattern.compile(
        "^(.+?)[\\s:–-]+(?:(?:часть|part|глава)\\s*)?([1-9][0-9]?|i{1,3}|iv|vi{0,3}|ix|x)$");
    final String title, year;
    final boolean all;

    MovieQuery(String raw) {
        String s = raw.toLowerCase(Locale.ROOT).replaceAll("<unk>|\\bunk\\b", " ")
            .replaceAll("[«»“”\"]", "").replaceAll("\\s+", " ").trim()
            .replaceFirst("[.?!]+$", "")
            .replaceFirst("^(?:(?:найди|найти|поищи|поискать|покажи|показать|где посмотреть|где смотреть) (?:мне )?)?", "");
        all = s.matches("^(?:все части|трилогия|трилогию|все фильмы) .+|.+ все части$");
        s = s.replaceFirst("^(?:все части|трилогия|трилогию|все фильмы) ", "")
             .replaceFirst("^(?:фильм|фильма|кино) ", "").replaceFirst(" все части$", "").trim();
        Matcher date = YEAR.matcher(s);
        year = date.matches() ? date.group(2) : "";
        title = year.isEmpty() ? s : date.group(1);
    }

    private static String key(String value) {
        Matcher m = PART.matcher(value.toLowerCase(Locale.ROOT).trim());
        if (!m.matches()) return MovieIdentity.normalize(value);
        String part = m.group(2);
        String[] roman = {"", "i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x"};
        for (int i=1; i<roman.length; i++) if (roman[i].equals(part)) part = Integer.toString(i);
        return MovieIdentity.normalize(m.group(1)) + "#" + part;
    }

    String lookupTitle() {
        Matcher part = PART.matcher(title);
        return part.matches() ? part.group(1) : title;
    }
    boolean matches(String name) { return !title.isEmpty() && (key(title).equals(key(name)) || key(title).equals(key(name)+"#1")); }
    boolean canExpand() { return year.isEmpty() && (all || !PART.matcher(title).matches()); }
    boolean related(String name) {
        String base = MovieIdentity.normalize(title);
        String normalized = MovieIdentity.normalize(name);
        return base.length() >= 3 && normalized.startsWith(base) && !normalized.equals(base);
    }
    boolean collectionName(String name) {
        return matches(name.toLowerCase(Locale.ROOT)
                .replaceFirst("\\s*(?:[(](?:коллекция|collection)[)]|коллекция|collection)$", "").trim());
    }
}
