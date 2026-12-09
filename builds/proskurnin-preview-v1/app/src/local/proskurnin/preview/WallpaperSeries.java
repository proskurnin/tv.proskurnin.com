package local.proskurnin.preview;

/** Free downloads listed by Jetson Creative. Hashes cover the original publisher ZIPs. */
enum WallpaperSeries {
    BIG_SUR("big-sur", "Big Sur", "BigSur", "BigSur-1", 157470555, "b0008e1a6925f32a332f4be5e150512f860b419fa3388c1c899319b3e17cacad"),
    GOLDEN_GATE("golden-gate", "Golden Gate", "GoldenGate", "GoldenGate", 130364667, "0be03a90850da89411f59e85876a699b74c6dc5675645f08d4263f215c37cb20"),
    TAHOE("tahoe-2026", "Tahoe 2026", "Tahoe-2026", "Tahoe-2026", 114134183, "c67b2e000cf44f72d468bdd8b687d53fe3eb377091790a6a9391c4bc46bf8813"),
    MONTEREY("monterey-bay-1", "Monterey Bay № 1", "Monterey-Bay-1", "Monterey-Bay-1", 204902457, "3772446527cc778f1f5fec44c4c9d218e5382ac05be213954933c559c6cefca0"),
    EARTH("earth-from-iss", "Earth from ISS", "Earth", "Earth", 101377568, "259d14f9b0f99f5e7a76cd0ac3b6d0bfbdd49adf60f26e6e4767a42d3f9a4ef4");

    static final String SOURCE = "24 Hour Wallpaper · Jetson Creative\nwindows.24hourwallpaper.com";
    final String id, title, file, prefix, sha256;
    final int bytes;

    WallpaperSeries(String id, String title, String file, String prefix, int bytes, String sha256) {
        this.id = id;
        this.title = title;
        this.file = file + "-Windows.zip";
        this.prefix = "24hr-" + prefix;
        this.bytes = bytes;
        this.sha256 = sha256;
    }

    static WallpaperSeries fromId(String id) {
        for (WallpaperSeries series : values()) if (series.id.equals(id)) return series;
        return BIG_SUR;
    }
}
