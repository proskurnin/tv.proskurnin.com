package local.proskurnin.ninopanel;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.Locale;

/** Device-only ADB identity. Neither the Mac key nor a private key file is used. */
final class TvKey {
    private static final String ALIAS = "nino-panel-power-v1";
    private static final String STORE = "AndroidKeyStore";
    private final PrivateKey key;
    private final byte[] encoded;

    TvKey(boolean enroll) throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            if (!enroll) throw new IllegalStateException("Pairing required");
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA", STORE);
            gen.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build());
            gen.generateKeyPair();
        }
        key = (PrivateKey) store.getKey(ALIAS, null);
        encoded = androidFormat((RSAPublicKey) store.getCertificate(ALIAS).getPublicKey());
    }

    private static void littleEndian(ByteBuffer b, BigInteger n) {
        byte[] bytes = n.toByteArray();
        for (int i = 0; i < 256; i++) b.put(i < bytes.length ? bytes[bytes.length - 1 - i] : 0);
    }

    // ADB's Android public-key wire format, 64 little-endian 32-bit words.
    private static byte[] androidFormat(RSAPublicKey pub) {
        BigInteger n = pub.getModulus();
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(n.modInverse(BigInteger.ONE.shiftLeft(32)).negate().intValue());
        littleEndian(b, n);
        littleEndian(b, BigInteger.ONE.shiftLeft(4096).mod(n));
        return b.putInt(pub.getPublicExponent().intValue()).array();
    }

    String fingerprint() throws Exception {
        StringBuilder label = new StringBuilder();
        for (byte x : MessageDigest.getInstance("MD5").digest(encoded)) {
            if (label.length() > 0) label.append(':');
            label.append(String.format(Locale.US, "%02X", x & 255));
        }
        return label.toString();
    }

    byte[] enrollment() {
        return (Base64.encodeToString(encoded, Base64.NO_WRAP) + " panel-power@xiaomi\0")
                .getBytes(StandardCharsets.US_ASCII);
    }

    byte[] sign(byte[] challenge) throws Exception {
        if (challenge.length != 20) throw new IllegalArgumentException();
        // Android 9 adbd already supplies the 20-byte digest. Do not hash it again.
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(key);
        s.update(new byte[]{48,33,48,9,6,5,43,14,3,2,26,5,0,4,20});
        s.update(challenge);
        return s.sign();
    }
}
