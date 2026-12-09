package local.proskurnin.preview;

public class CinemaPackagesTest {
    public static void main(String[] args) {
        String standard = "tv.okko.androidtv";
        String xiaomi = "ru.more.play";
        for (String pkg : new String[]{standard, xiaomi}) {
            if (!pkg.equals(CinemaPackages.installed(2, pkg::equals)) || !CinemaPackages.known(pkg))
                throw new AssertionError(pkg);
        }
        if (!standard.equals(CinemaPackages.installed(2, pkg -> true)))
            throw new AssertionError("Okko package priority");
        if (CinemaPackages.installed(2, pkg -> false) != null || CinemaPackages.known("ru.more"))
            throw new AssertionError("Absent or unknown package");
    }
}
