package dev.ioncher.bridge;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** A bounded artwork/visibility key, distinct from a package. Never send the shortcut ID. */
public final class ShortcutIcon {
    private static final String PREFIX = "shortcut:";
    private static final String HEX = "0123456789abcdef";
    public static String key(String identity) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(PREFIX);
            for (byte b : digest) result.append(HEX.charAt((b & 255) >>> 4)).append(HEX.charAt(b & 15));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    public static boolean valid(String value) {
        if (value == null || value.length() != PREFIX.length() + 64 || !value.startsWith(PREFIX)) return false;
        for (int i = PREFIX.length(); i < value.length(); i++) if (HEX.indexOf(value.charAt(i)) < 0) return false;
        return true;
    }
    private ShortcutIcon() {}
}
