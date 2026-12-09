package local.proskurnin.preview;

import java.util.function.Predicate;

/** Android package candidates in the same order as the movie card's cinema tiles. */
final class CinemaPackages {
    private static final String[][] PACKAGES = {
        {"ru.kinopoisk.tv"}, {"ru.ivi.client"}, {"tv.okko.androidtv", "ru.more.play"},
        {"gpm.tnt_premier"}, {"mobi.zona"}, {"com.lazycatsoftware.lmd"},
        {"ru.mts.mtstv"}, {"ru.rt.video.app.tv"}
    };

    static String installed(int cinema, Predicate<String> launchable) {
        for (String candidate : PACKAGES[cinema]) {
            if (launchable.test(candidate)) return candidate;
        }
        return null;
    }

    static boolean known(String pkg) {
        for (String[] cinema : PACKAGES) {
            for (String candidate : cinema) {
                if (candidate.equals(pkg)) return true;
            }
        }
        return false;
    }
}
