package local.proskurnin.cpurecovery;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Local adbd only. No caller-supplied destination, service, arguments or paths. */
final class LocalStats {
    private static final String JAR = "/data/local/tmp/proskurnin-stats.jar";
    private static final String HASH = "c22981520e94992057714db449251b5f7a504ae6f0998541205bb2233580665b";
    private static final String HELPER = "app_process /system/bin local.proskurnin.stats.StatsBridge";
    private static final String CHECK =
        "exec:[ \"$(getprop ro.product.model)\" = MiTV-MSSP1 ] && [ \"$(getprop ro.product.device)\" = nino ] || exit 1; "
        + "[ \"$(sha256sum " + JAR + " |cut -d ' ' -f1)\" = " + HASH + " ] || exit 2; "
        + "export CLASSPATH=" + JAR + "; "
        + "if [ \"$(" + HELPER + " --ping)\" = 'NO DATA' ]; then "
        + "nohup " + HELPER + " </dev/null >/dev/null 2>&1 & sleep 3; fi; "
        + HELPER + " --ping\0";

    static boolean supported() {
        return "MiTV-MSSP1".equals(Build.MODEL) && "nino".equals(Build.DEVICE)
                && "5925".equals(Build.VERSION.INCREMENTAL) && Build.VERSION.SDK_INT == 28;
    }

    static synchronized boolean check(Context c, TvKey key, boolean pair) throws Exception {
        if (!supported() || Settings.Global.getInt(c.getContentResolver(),
                Settings.Global.ADB_ENABLED, 0) != 1) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 5555), 2000);
            socket.setSoTimeout(8000);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            send(out, CNXN, 0x01000000, 4096, "host::\0".getBytes(StandardCharsets.US_ASCII));
            Frame token = new Frame(in);
            if (token.type != AUTH || token.a != 1) return false;
            send(out, AUTH, 2, 0, key.sign(token.data));
            Frame reply = new Frame(in);
            if (reply.type == AUTH && reply.a == 1 && pair) {
                socket.setSoTimeout(100000);
                send(out, AUTH, 3, 0, key.enrollment());
                reply = new Frame(in);
                socket.setSoTimeout(8000);
            }
            if (reply.type != CNXN) return false;
            send(out, OPEN, 1, 0, CHECK.getBytes(StandardCharsets.US_ASCII));
            Frame ack = new Frame(in);
            if (ack.type != OKAY || ack.b != 1 || ack.a == 0) return false;
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                Frame f = new Frame(in);
                if (f.b != 1 || f.a != ack.a) return false;
                if (f.type == CLSE) return result.toString().trim().equals("READY");
                if (f.type != WRTE) return false;
                result.append(new String(f.data, StandardCharsets.US_ASCII));
                send(out, OKAY, 1, f.a, new byte[0]);
            }
            return false;
        }
    }

    private static final int CNXN=0x4e584e43, AUTH=0x48545541, OPEN=0x4e45504f,
            OKAY=0x59414b4f, WRTE=0x45545257, CLSE=0x45534c43;

    private static int sum(byte[] data) {
        int result = 0;
        for (byte x : data) result += x & 255;
        return result;
    }

    private static void send(OutputStream out, int type, int a, int b, byte[] data) throws IOException {
        out.write(ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(type).putInt(a).putInt(b).putInt(data.length).putInt(sum(data)).putInt(~type).array());
        out.write(data);
        out.flush();
    }

    private static final class Frame {
        final int type, a, b;
        final byte[] data;
        Frame(DataInputStream in) throws IOException {
            byte[] header = new byte[24];
            in.readFully(header);
            ByteBuffer buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            type = buf.getInt();
            a = buf.getInt();
            b = buf.getInt();
            int length = buf.getInt(), check = buf.getInt();
            if (length < 0 || length > 4096 || buf.getInt() != ~type) throw new IOException();
            data = new byte[length];
            in.readFully(data);
            if (sum(data) != check) throw new IOException();
        }
    }
}
