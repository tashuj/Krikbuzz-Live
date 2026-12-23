package com.krikbuzz.push;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * VAPID identity for Web Push. Taken from VAPID_PUBLIC_KEY / VAPID_PRIVATE_KEY when set, otherwise generated
 * once and stored in the `settings` table so every instance (and every restart) uses the same keys.
 * Changing keys invalidates existing browser subscriptions, which is why they must not be regenerated per boot.
 */
@Component
public class VapidKeys {
    private static final Logger log = LoggerFactory.getLogger(VapidKeys.class);
    private final String publicKey;
    private final String privateKey;

    public VapidKeys(JdbcTemplate jdbc, @Value("${app.push.public-key:}") String envPub, @Value("${app.push.private-key:}") String envPriv) {
        if (Security.getProvider("BC") == null) Security.addProvider(new BouncyCastleProvider());
        if (!envPub.isBlank() && !envPriv.isBlank()) {
            publicKey = envPub; privateKey = envPriv;
            return;
        }
        String pub = read(jdbc, "vapid.public"), priv = read(jdbc, "vapid.private");
        if (pub == null || priv == null) {
            String[] k = generate();
            try {
                jdbc.update("insert into settings(k, v) values (?, ?)", "vapid.public", k[0]);
                jdbc.update("insert into settings(k, v) values (?, ?)", "vapid.private", k[1]);
                log.info("Generated VAPID keys for Web Push (stored in settings table)");
            } catch (DuplicateKeyException raced) { /* another instance won: read theirs below */ }
            pub = read(jdbc, "vapid.public"); priv = read(jdbc, "vapid.private");
        }
        publicKey = pub; privateKey = priv;
    }

    private static String read(JdbcTemplate jdbc, String k) {
        var l = jdbc.queryForList("select v from settings where k = ?", String.class, k);
        return l.isEmpty() ? null : l.get(0);
    }

    /** @return [publicKey, privateKey], both base64url without padding (the format browsers and web-push expect). */
    public static String[] generate() {
        try {
            if (Security.getProvider("BC") == null) Security.addProvider(new BouncyCastleProvider());
            KeyPairGenerator g = KeyPairGenerator.getInstance("ECDH", "BC");
            g.initialize(new ECGenParameterSpec("prime256v1"));
            KeyPair kp = g.generateKeyPair();
            byte[] pub = ((ECPublicKey) kp.getPublic()).getQ().getEncoded(false); // 65 bytes, uncompressed point
            BigInteger d = ((ECPrivateKey) kp.getPrivate()).getD();
            byte[] raw = d.toByteArray(), priv = new byte[32];
            System.arraycopy(raw, Math.max(0, raw.length - 32), priv, Math.max(0, 32 - raw.length), Math.min(32, raw.length));
            Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
            return new String[]{enc.encodeToString(pub), enc.encodeToString(priv)};
        } catch (Exception e) {
            throw new IllegalStateException("Could not generate VAPID keys", e);
        }
    }

    public String publicKey() { return publicKey; }
    public String privateKey() { return privateKey; }
}
