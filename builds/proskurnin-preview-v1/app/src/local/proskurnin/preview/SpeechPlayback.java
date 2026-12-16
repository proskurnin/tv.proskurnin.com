package local.proskurnin.preview;

import android.content.Context;
import android.media.*;
import android.os.*;
import android.util.Base64;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Keep only the current answer in RAM. Neither text nor audio is logged or saved. */
final class SpeechPlayback {
    interface Listener { void state(String value); }
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final BooleanSupplier allowed;
    private final Listener listener;
    private final AudioManager audio;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private CancellationSignal cancel;
    private int generation;
    private boolean closed;
    private String cachedId;
    private byte[] cached;
    boolean active;

    SpeechPlayback(Context c, BooleanSupplier a, Listener l) {
        context = c.getApplicationContext();
        allowed = a;
        listener = l;
        audio = context.getSystemService(AudioManager.class);
    }

    static final class Clip extends MediaDataSource {
        private final byte[] bytes;
        Clip(byte[] bytes) { this.bytes = bytes; }
        @Override public int readAt(long pos, byte[] out, int offset, int count) {
            if (count == 0) return 0;
            if (pos < 0 || pos >= bytes.length) return -1;
            int size = Math.min(count, bytes.length - (int)pos);
            System.arraycopy(bytes, (int)pos, out, offset, size);
            return size;
        }
        @Override public long getSize() { return bytes.length; }
        @Override public void close() {}
    }

    void play(String id) {
        stop();
        if (closed || !allowed.getAsBoolean() || id.isEmpty()) return;
        int token = generation;
        active = true;
        listener.state("loading");
        if (id.equals(cachedId) && cached != null) {
            prepare(token);
            return;
        }
        forget();
        CancellationSignal signal = new CancellationSignal();
        cancel = signal;
        worker.execute(() -> {
            try {
                JSONObject result = ApiClient.request(context, "ai/speech", new JSONObject().put("speech_id", id), signal);
                signal.throwIfCanceled();
                if (!"audio/mpeg".equals(result.optString("mime"))) throw new IOException("FORMAT");
                byte[] bytes = Base64.decode(result.getString("audio_base64"), Base64.DEFAULT);
                if (bytes.length < 128 || bytes.length > 1048576) throw new IOException("LIMIT");
                handler.post(() -> {
                    if (token != generation) return;
                    cancel = null;
                    if (!allowed.getAsBoolean()) { stop(); return; }
                    cachedId = id;
                    cached = bytes;
                    prepare(token);
                });
            } catch (Exception e) {
                String reason = "speech_expired".equals(e.getMessage()) ? "expired" : "error";
                handler.post(() -> finish(token, reason));
            }
        });
    }

    private void prepare(int token) {
        try {
            player = new MediaPlayer();
            AudioAttributes attrs = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
            player.setAudioAttributes(attrs);
            player.setDataSource(new Clip(cached));
            player.setOnPreparedListener(mp -> {
                if (token != generation) return;
                if (!allowed.getAsBoolean()) { stop(); return; }
                try {
                    focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(attrs)
                            .setOnAudioFocusChangeListener(change -> {
                                if (change < 0) finish(token, "focus");
                            }, handler).build();
                    if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                        finish(token, "focus");
                        return;
                    }
                    mp.start();
                    listener.state("playing");
                } catch (RuntimeException error) { finish(token, "error"); }
            });
            player.setOnCompletionListener(mp -> finish(token, "completed"));
            player.setOnErrorListener((mp, what, extra) -> { finish(token, "error"); return true; });
            player.prepareAsync();
        } catch (Exception error) { finish(token, "error"); }
    }

    private void finish(int token, String state) {
        if (token != generation) return;
        if ("error".equals(state)) forget();
        stop();
        listener.state(state);
    }

    void forget() { cached = null; cachedId = null; }

    void stop() {
        generation++;
        active = false;
        if (cancel != null) { cancel.cancel(); cancel = null; }
        if (player != null) { player.release(); player = null; }
        if (focus != null) { audio.abandonAudioFocusRequest(focus); focus = null; }
        listener.state("idle");
    }

    void close() { closed = true; stop(); forget(); worker.shutdownNow(); }
}
