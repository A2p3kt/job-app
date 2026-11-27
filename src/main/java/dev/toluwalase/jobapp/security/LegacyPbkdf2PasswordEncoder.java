package dev.toluwalase.jobapp.security;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Verifies password hashes written by JobApp v1 ({@code base64(salt):base64(hash)},
 * PBKDF2WithHmacSHA256, 10,000 iterations, 256-bit key).
 * <p>
 * v1 hashes carry no {@code {id}} prefix, so {@link SecurityConfig} registers this
 * encoder as the delegating encoder's fallback for matching. New hashes are written
 * with bcrypt, and legacy hashes are upgraded on the user's next successful sign-in
 * via {@link AppUserDetailsService#updatePassword}.
 */
public class LegacyPbkdf2PasswordEncoder implements PasswordEncoder {

    private static final int ITERATIONS = 10_000;
    private static final int KEY_LENGTH = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Produces a v1-format hash. Only kept so tests and fixtures can create legacy
     * hashes; application code encodes new passwords through the delegating encoder.
     */
    @Override
    public String encode(CharSequence rawPassword) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] hash = derive(rawPassword, salt);
        return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(hash);
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || !encodedPassword.contains(":")) {
            return false;
        }
        try {
            String[] parts = encodedPassword.split(":", 2);
            byte[] salt = Base64.getDecoder().decode(parts[0]);
            byte[] expected = Base64.getDecoder().decode(parts[1]);
            return MessageDigest.isEqual(expected, derive(rawPassword, salt));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        return true;
    }

    private static byte[] derive(CharSequence rawPassword, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(rawPassword.toString().toCharArray(), salt, ITERATIONS, KEY_LENGTH);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException ex) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 unavailable", ex);
        } finally {
            spec.clearPassword();
        }
    }
}
