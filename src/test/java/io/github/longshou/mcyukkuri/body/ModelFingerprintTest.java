package io.github.longshou.mcyukkuri.body;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelFingerprintTest {
    private static ModelFingerprint reference(byte[] bytes) {
        try {
            MessageDigest original = MessageDigest.getInstance("SHA-256");
            MessageDigest unix = MessageDigest.getInstance("SHA-256");
            MessageDigest windows = MessageDigest.getInstance("SHA-256");
            original.update(bytes);
            for (int i = 0; i < bytes.length; i++) {
                byte value = bytes[i];
                if (value == '\r' && i + 1 < bytes.length && bytes[i + 1] == '\n') continue;
                unix.update(value);
                if (value == '\n') windows.update((byte) '\r');
                windows.update(value);
            }
            var hex = HexFormat.of();
            return new ModelFingerprint(hex.formatHex(original.digest()),
                    hex.formatHex(unix.digest()), hex.formatHex(windows.digest()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void matchesByteByByteReferenceAcrossLineEndingEdges() {
        String[] cases = {
            "",
            "a",
            "\r",
            "\n",
            "\r\n",
            "\r\r\n",
            "\n\r\n",
            "\r\n\r",
            "\r\n\r\n",
            "\n\n\r\r\n\n",
            "a\nb\rc\r\nd\n",
            "no-newlines",
            "{\n  \"k\": \"v\",\n  \"n\": 1\n}\n",
            "{\r\n  \"k\": \"v\",\r\n  \"n\": 1\r\n}\r\n"
        };
        for (String sample : cases) {
            byte[] bytes = sample.getBytes(StandardCharsets.UTF_8);
            assertEquals(reference(bytes), ModelFingerprint.of(bytes), "Mismatch for " + sample.replace("\r", "\\r").replace("\n", "\\n"));
        }
    }

    @Test
    void lfAndCrlfFilesShareNormalizedDigests() {
        String lf = "{\n  \"format\": 1,\n  \"name\": \"reimu\"\n}\n";
        String crlf = lf.replace("\n", "\r\n");
        ModelFingerprint a = ModelFingerprint.of(lf.getBytes(StandardCharsets.UTF_8));
        ModelFingerprint b = ModelFingerprint.of(crlf.getBytes(StandardCharsets.UTF_8));
        assertEquals(a.lf(), b.lf());
        assertEquals(a.crlf(), b.crlf());
        assertTrue(a.matches(b.raw()));
        assertTrue(b.matches(a.raw()));
    }
}
