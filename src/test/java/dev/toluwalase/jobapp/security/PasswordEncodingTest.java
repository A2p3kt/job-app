package dev.toluwalase.jobapp.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Verifies the password-hash migration path: v1 PBKDF2 hashes keep working,
 * new hashes use bcrypt, and v1 hashes are flagged for upgrade.
 */
class PasswordEncodingTest {

    /**
     * A v1-format hash for "MySecurePass#2026" generated independently with Python's
     * hashlib.pbkdf2_hmac('sha256', ..., salt=bytes(range(16)), 10000, 32).
     */
    private static final String V1_HASH =
            "AAECAwQFBgcICQoLDA0ODw==:sUgtqRcWB+g8vv0zsIJM6A+QH8/CJNtQrUs4FMn0axs=";

    private final PasswordEncoder encoder = new SecurityConfig(false).passwordEncoder();
    private final LegacyPbkdf2PasswordEncoder legacy = new LegacyPbkdf2PasswordEncoder();

    @Test
    @DisplayName("Legacy encoder verifies hashes written by JobApp v1")
    void legacyEncoderVerifiesV1Hashes() {
        assertTrue(legacy.matches("MySecurePass#2026", V1_HASH));
        assertFalse(legacy.matches("WrongPassword", V1_HASH));
        assertFalse(legacy.matches("", V1_HASH));
        assertFalse(legacy.matches(null, V1_HASH));
        assertFalse(legacy.matches("MySecurePass#2026", "corrupted-hash"));
        assertFalse(legacy.matches("MySecurePass#2026", "not-base64!:also-not"));
    }

    @Test
    @DisplayName("Application encoder accepts un-prefixed v1 hashes and flags them for upgrade")
    void delegatingEncoderAcceptsAndUpgradesV1Hashes() {
        assertTrue(encoder.matches("MySecurePass#2026", V1_HASH));
        assertFalse(encoder.matches("WrongPassword", V1_HASH));
        assertTrue(encoder.upgradeEncoding(V1_HASH));
    }

    @Test
    @DisplayName("New passwords are hashed with bcrypt and need no upgrade")
    void newHashesUseBcrypt() {
        String hash = encoder.encode("SuperSecret123!");
        assertTrue(hash.startsWith("{bcrypt}"));
        assertTrue(encoder.matches("SuperSecret123!", hash));
        assertFalse(encoder.matches("SuperSecret123?", hash));
        assertFalse(encoder.upgradeEncoding(hash));
    }
}
