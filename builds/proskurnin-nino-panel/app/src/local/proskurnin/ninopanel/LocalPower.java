package local.proskurnin.ninopanel;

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
final class LocalPower {
    private static final String MODEL =
        "exec:[ \"$(getprop ro.product.model)\" = MiTV-MSSP1 ] && [ \"$(getprop ro.product.device)\" = nino ] "
        + "&& [ \"$(getprop ro.build.version.incremental)\" = 5925 ] || exit 1; ";
    private static final String CHECK = MODEL + "test -x /system/bin/reboot && echo READY\0";
    // No input from IPC is ever interpolated into a shell command.
    private static final String OFF = MODEL
        + "sync || exit 1; "
        + "dumpsys media_session | grep -q 'state=PlaybackState {state=3' && exit 1; "
        + "dumpsys power | grep -q 'mWakefulness=Awake' || exit 1; "
        + "dumpsys activity activities | grep mResumedActivity | head -1 | grep -Fq ' local.proskurnin.preview/.NinoPanelActivity ' || exit 1; "
        + "[ \"$(settings get global power_picture_off)\" = 0 ] || exit 1; "
        + "exec /system/bin/reboot -p userrequested\0";

    static boolean supported() {
        return "MiTV-MSSP1".equals(Build.MODEL) && "nino".equals(Build.DEVICE)
                && "5925".equals(Build.VERSION.INCREMENTAL) && Build.VERSION.SDK_INT == 28;
    }

    static synchronized boolean check(Context c, TvKey key, boolean pair) throws Exception {
        return transact(c,key,pair,null);
    }

    static boolean powerOff(Context c, java.util.function.BooleanSupplier valid) throws Exception {
        return transact(c,new TvKey(false),false,java.util.Objects.requireNonNull(valid));
    }

    private static synchronized boolean transact(Context c,TvKey key,boolean pair,
            java.util.function.BooleanSupplier valid) throws Exception {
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
            if (valid!=null && !valid.getAsBoolean()) return false;
            send(out, OPEN, 1, 0, (valid==null?CHECK:OFF).getBytes(StandardCharsets.US_ASCII));
            Frame ack = new Frame(in);
            if (ack.type != OKAY || ack.b != 1 || ack.a == 0) return false;
            if(valid!=null) {
                // Keep the transport alive until the shell exits or Android stops adbd.
                socket.setSoTimeout(12000);
            }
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
