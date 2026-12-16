package local.proskurnin.preview;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.SystemClock;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import org.json.JSONObject;

/** Bounded download to the authenticated RU node. Only the worker touches the network. */
final class NetworkSpeedProbe {
    private static final long LIMIT = 16L * 1024 * 1024;
    private final Context context;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler();
    private final Runnable changed;
    private final int boot;
    private final Runnable begin = () -> start(false);
    private final SpeedPolicy policy = new SpeedPolicy();
    private String key = "", suffix = "";
    private CancellationSignal cancel;

    NetworkSpeedProbe(Context c, Runnable changed) {
        context = c.getApplicationContext();
        prefs = c.getSharedPreferences("preview", 0);
        boot = android.provider.Settings.Global.getInt(context.getContentResolver(), "boot_count", -1);
        this.changed = changed;
    }

    void networkChanged(String next) {
        if (!next.isEmpty()) next = boot + ":" + next;
        if (!policy.changeNetwork(next)) return;
        stop();
        key = next;
    }

    private double cached() {
        double value = Double.longBitsToDouble(prefs.getLong("speed_value", 0));
        return policy.fresh(prefs.getString("speed_network", ""), prefs.getLong("speed_at", 0),
                System.currentTimeMillis(), value) ? value : Double.NaN;
    }

    String label() {
        double value = cached();
        String result = Double.isFinite(value)
                ? String.format(new Locale("ru"), " · ↓ %.1f Мбит/с · до RU", value) : "";
        return result + suffix;
    }

    void focus(boolean value) {
        long now = SystemClock.elapsedRealtime();
        if (!policy.focus(value, now)) return;
        if (!value) {
            stop();
            return;
        }
        long delay = policy.delay(now, Double.isFinite(cached()));
        if (delay < 0) return;
        suffix = delay > SpeedPolicy.DWELL_MS ? " · ожидаю повтора" : " · замер скорости…";
        handler.postDelayed(begin, delay);
    }

    private void stop() {
        handler.removeCallbacks(begin);
        if (cancel != null) cancel.cancel();
        cancel = null;
        suffix = "";
    }

    void force() { start(true); }

    private void start(boolean manual) {
        int token = policy.begin(SystemClock.elapsedRealtime(), manual, Double.isFinite(cached()));
        if (token < 0) return;
        handler.removeCallbacks(begin);
        suffix = " · измеряю…";
        changed.run();
        CancellationSignal signal = new CancellationSignal();
        cancel = signal;
        Runnable timeout = signal::cancel;
        handler.postDelayed(timeout, 9000);
        new Thread(() -> {
            double value = Double.NaN;
            String error = "замер недоступен";
            HttpURLConnection connection = null;
            try {
                JSONObject config = ApiClient.privateJson(context, "api-client.json");
                String base = ApiEndpoint.validate(config.getString("base_url"));
                connection = (HttpURLConnection) new URL(base + "network/speed").openConnection();
                HttpURLConnection request = connection;
                // disconnect() can wait for a socket read. Never do it on the UI thread.
                signal.setOnCancelListener(() -> new Thread(request::disconnect, "speed-close").start());
                signal.throwIfCanceled();
                connection.setConnectTimeout(4000);
                connection.setReadTimeout(2000);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestProperty("Authorization", "Bearer " + config.getString("token"));
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("Cache-Control", "no-cache");
                int status = connection.getResponseCode();
                if (status == 429) error = "сервер занят";
                else if (status == 200 && connection.getContentLengthLong() == LIMIT
                        && connection.getHeaderField("Content-Encoding") == null) {
                    value = measure(connection, signal);
                }
            } catch (java.net.SocketTimeoutException timeoutError) {
                error = "нет ответа";
            } catch (Exception unavailable) {
                // Never log credentials, endpoint or exception text.
            } finally {
                handler.removeCallbacks(timeout);
                signal.setOnCancelListener(null);
                if (connection != null) connection.disconnect();
            }
            final double result = signal.isCanceled() ? Double.NaN : value;
            final String message = signal.isCanceled() ? "нет ответа" : error;
            handler.post(() -> complete(token, result, message));
        }, "network-speed").start();
    }

    private double measure(HttpURLConnection connection, CancellationSignal signal) throws Exception {
        long bytes = 0, elapsed = 0, start = SystemClock.elapsedRealtime();
        try (InputStream in = connection.getInputStream()) {
            byte[] buffer = new byte[32768];
            while (bytes < LIMIT) {
                signal.throwIfCanceled();
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, LIMIT - bytes));
                if (n < 0) return Double.NaN;
                bytes += n;
                elapsed = SystemClock.elapsedRealtime() - start;
                if (elapsed >= 5000) break;
            }
        }
        return bytes >= 131072 && elapsed >= 100 ? bytes * 8.0 / (elapsed * 1000.0) : Double.NaN;
    }

    private void complete(int token, double value, String error) {
        boolean success = Double.isFinite(value) && value > 0;
        if (!policy.finish(token, SystemClock.elapsedRealtime(), success)) return;
        cancel = null;
        if (success) {
            prefs.edit().putLong("speed_at", System.currentTimeMillis())
                    .putLong("speed_value", Double.doubleToLongBits(value))
                    .putString("speed_network", key).apply();
            suffix = "";
            android.util.Log.i("ProskurninSpeed", "node=RU mbps=" + value);
        } else if (policy.takeRetry()) {
            suffix = " · " + error + " · повтор через минуту";
            handler.postDelayed(begin, SpeedPolicy.RETRY_MS);
        } else {
            suffix = " · " + error + " · удерживайте OK";
        }
        changed.run();
    }
}
