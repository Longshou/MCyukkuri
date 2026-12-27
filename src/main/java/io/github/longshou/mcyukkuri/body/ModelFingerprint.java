package io.github.longshou.mcyukkuri.body;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Model identity independent of Git's LF/CRLF checkout conversion.
 * Existing export hashes are retained for provenance.
 * No JSON values, spaces, ordering, or final newlines are discarded.
 */
public record ModelFingerprint(String raw, String lf, String crlf) {
    private static final byte[] CRLF = {'\r', '\n'};

    public static ModelFingerprint of(byte[] bytes) {
        try {
            MessageDigest original = MessageDigest.getInstance("SHA-256");
            MessageDigest unix = MessageDigest.getInstance("SHA-256");
            MessageDigest windows = MessageDigest.getInstance("SHA-256");
            original.update(bytes);
            int unixStart = 0, winStart = 0, len = bytes.length;
            for (int i = 0; i < len; i++) {
                byte value = bytes[i];
                if (value == '\r' && i + 1 < len && bytes[i + 1] == '\n') {
                    if (i > unixStart) unix.update(bytes, unixStart, i - unixStart);
                    unixStart = i + 1;
                    i++;
                } else if (value == '\n') {
                    if (i > winStart) windows.update(bytes, winStart, i - winStart);
                    windows.update(CRLF);
                    winStart = i + 1;
                }
            }
            var hex = HexFormat.of();
            String rawHex = hex.formatHex(original.digest());
            String lfHex;
            if (unixStart == 0) {
                lfHex = rawHex;
            } else {
                if (len > unixStart) unix.update(bytes, unixStart, len - unixStart);
                lfHex = hex.formatHex(unix.digest());
            }
            String crlfHex;
            if (winStart == 0) {
                crlfHex = rawHex;
            } else {
                if (len > winStart) windows.update(bytes, winStart, len - winStart);
                crlfHex = hex.formatHex(windows.digest());
            }
            return new ModelFingerprint(rawHex, lfHex, crlfHex);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    public boolean matches(String expected) {
        return raw.equals(expected) || lf.equals(expected) || crlf.equals(expected);
    }
}

