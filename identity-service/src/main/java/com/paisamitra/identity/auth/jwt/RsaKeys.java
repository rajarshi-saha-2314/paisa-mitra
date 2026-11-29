package com.paisamitra.identity.auth.jwt;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

/** Loads or generates the RSA key pair used to sign access tokens (plain JDK, no extra libraries). */
public final class RsaKeys {

    private static final String PKCS8_HEADER = "-----BEGIN PRIVATE KEY-----";
    private static final String PKCS8_FOOTER = "-----END PRIVATE KEY-----";

    private RsaKeys() {
    }

    /**
     * Reads a PKCS#8 PEM private key (what {@code openssl genpkey -algorithm RSA} writes) and derives
     * its public key from the CRT parameters, so only ONE file (the private key) has to be managed.
     */
    public static KeyPair readPkcs8Pem(Path pemFile) {
        try {
            String pem = Files.readString(pemFile, StandardCharsets.US_ASCII).trim();
            if (pem.contains("BEGIN RSA PRIVATE KEY")) {
                throw new IllegalStateException("JWT key " + pemFile + " is PKCS#1. Convert it with: "
                        + "openssl pkcs8 -topk8 -nocrypt -in old.pem -out jwt-private.pem");
            }
            if (!pem.startsWith(PKCS8_HEADER) || !pem.endsWith(PKCS8_FOOTER)) {
                throw new IllegalStateException("JWT key " + pemFile + " is not a PKCS#8 PEM private key");
            }
            String base64 = pem.substring(PKCS8_HEADER.length(), pem.length() - PKCS8_FOOTER.length());
            byte[] der = Base64.getMimeDecoder().decode(base64);

            KeyFactory factory = KeyFactory.getInstance("RSA");
            var privateKey = (RSAPrivateCrtKey) factory.generatePrivate(new PKCS8EncodedKeySpec(der));
            var publicKey = factory.generatePublic(
                    new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            return new KeyPair(publicKey, privateKey);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read JWT key file " + pemFile, e);
        } catch (GeneralSecurityException | ClassCastException e) {
            throw new IllegalStateException("JWT key file " + pemFile + " is not a valid RSA private key", e);
        }
    }

    /** A fresh 2048-bit pair, used only in dev/test when no key file is configured. */
    public static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("RSA not available", e);
        }
    }

    /** Writes a key pair's private key as PKCS#8 PEM (used by tests for a round trip). */
    public static String toPkcs8Pem(KeyPair keyPair) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(keyPair.getPrivate().getEncoded());
        return PKCS8_HEADER + "\n" + body + "\n" + PKCS8_FOOTER + "\n";
    }
}
