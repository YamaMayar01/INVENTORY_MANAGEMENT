package com.inventory;

import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Passwords {

    private static final String PREFIX = "#pbkdf2-sha256-v1#";

    static String hash(String password) {

        byte[] salt = new byte[16];

        new SecureRandom().nextBytes(salt);

        var encoder = Base64.getUrlEncoder().withoutPadding();

        return PREFIX
                + encoder.encodeToString(salt)
                + "#"
                + encoder.encodeToString(derive(password, salt));
    }

    static boolean matches(String password, String stored) {

        if (password == null || password.length() > 200
                || stored == null || !stored.startsWith(PREFIX)) {
            return false;
        }

        String[] parts = stored.substring(PREFIX.length()).split("#", -1);

        if (parts.length != 2) {
            return false;
        }

        try {
            var decoder = Base64.getUrlDecoder();

            byte[] salt = decoder.decode(parts[0]);
            byte[] expected = decoder.decode(parts[1]);

            return salt.length == 16
                    && expected.length == 32
                    && MessageDigest.isEqual(
                        expected, derive(password, salt)
                    );

        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) {

        PBEKeySpec key = new PBEKeySpec(
            password.toCharArray(), salt, 600000, 256
        );

        try {
            return SecretKeyFactory
                    .getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(key)
                    .getEncoded();

        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);

        } finally {
            key.clearPassword();
        }
    }
}