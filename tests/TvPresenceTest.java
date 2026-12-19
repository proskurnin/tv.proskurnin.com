package local.proskurnin.preview;

public class TvPresenceTest {
    public static void main(String[] args) {
        String pkg = "local.proskurnin.preview";
        if (!TvPresencePolicy.serviceEnabled(pkg + "/.HomeKeyService:" + pkg + "/local.proskurnin.preview.VoiceKeyService", pkg, "VoiceKeyService"))
            throw new AssertionError("full class name");
        if (!TvPresencePolicy.serviceEnabled("com.other/.X:" + pkg + "/.VoiceKeyService", pkg, "VoiceKeyService"))
            throw new AssertionError("short class name");
        if (TvPresencePolicy.serviceEnabled("com.other/.VoiceKeyService", pkg, "VoiceKeyService")
                || TvPresencePolicy.serviceEnabled(null, pkg, "VoiceKeyService")
                || TvPresencePolicy.serviceEnabled(pkg + "/.MyVoiceKeyService", pkg, "VoiceKeyService"))
            throw new AssertionError("foreign or missing service");
        if (!TvPresencePolicy.retry("on", 0) || !TvPresencePolicy.retry("on", 2) || TvPresencePolicy.retry("on", 3)
                || TvPresencePolicy.retry("off", 0) || TvPresencePolicy.retry("beat", 0))
            throw new AssertionError("retry policy");
        if (TvPresencePolicy.BEAT_MS != 300000L) throw new AssertionError("beat interval");
        TvPresencePolicy.Wake wake=new TvPresencePolicy.Wake();
        wake.reset(true);
        int old=wake.session;
        if(wake.begin(false)||!wake.begin(true)||wake.begin(true))throw new AssertionError("validation");
        if(wake.complete(old,false)!=3000||!wake.begin(true))throw new AssertionError("retry");
        wake.reset(false);
        if(wake.begin(true))throw new AssertionError("sleep");
        wake.reset(true);
        if(!wake.begin(true)||wake.complete(old,true)!=-1||!wake.sending)throw new AssertionError("obsolete");
        if(wake.complete(wake.session,true)!=-1||wake.begin(true))throw new AssertionError("duplicate on");
        String[][] groups = {{"youtube/channel?interval=60", "youtube"}, {"ai/cinema", "cinema"}, {"ai/speech", "speech"},
                {"ai/chat", "ai"}, {"ai/movies", "ai"}, {"tmdb/search/movie", "tmdb"}, {"dream/catalog", "dream"}};
        for (String[] g : groups) if (!g[1].equals(ApiHealth.group(g[0]))) throw new AssertionError(g[0]);
        if (ApiHealth.group("device/status") != null) throw new AssertionError("status is not an API group");
        if (!"RATE".equals(ApiHealth.code(new java.io.IOException("RATE")))) throw new AssertionError("known code");
        if (!"HTTP 502".equals(ApiHealth.code(new java.io.IOException("HTTP 502")))) throw new AssertionError("http code");
        if (!"UnknownHostException".equals(ApiHealth.code(new java.net.UnknownHostException("Unable to resolve host \"tv.example\""))))
            throw new AssertionError("host name must not leak");
        if (!"youtube_unavailable".equals(ApiHealth.staleCode("youtube_unavailable")) || !"stale".equals(ApiHealth.staleCode(""))
                || !"stale".equals(ApiHealth.staleCode("bad text: http://x")))
            throw new AssertionError("stale code");
        ApiHealth.clear();
        ApiHealth.record("weather", false, "HTTP 502", 1000L, 2000000L);
        ApiHealth.record(null, true, "", 1000L, 1L);
        ApiHealth.Entry w = ApiHealth.snapshot().get("weather");
        if (w == null || w.ok || w.ms != 1000000 || ApiHealth.snapshot().size() != 1) throw new AssertionError("record");
        System.out.println("TvPresenceTest OK");
    }
}
