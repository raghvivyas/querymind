package com.querymind.service;

import com.querymind.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-CBC encryption for tenant DB credentials stored at rest.
 *
 * Format of stored ciphertext: Base64(IV_16_bytes + ciphertext)
 * The IV is randomly generated per encryption to ensure semantic security —
 * encrypting the same plaintext twice produces different ciphertexts.
 *
 * Key derivation: the encryptionKey from AppProperties is padded/truncated to
 * exactly 32 bytes (256 bits) for AES-256.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EncryptionService {

    private static final String ALGORITHM = "AES/CBC/PKCS5Padding";
    private static final int    IV_LENGTH  = 16;
    private static final int    KEY_LENGTH = 32;

    private final AppProperties props;

    public String encrypt(String plaintext) {
        try {
            byte[]    key    = deriveKey(props.getEncryptionKey());
            byte[]    iv     = generateIv();
            Cipher    cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE,
                        new SecretKeySpec(key, "AES"),
                        new IvParameterSpec(iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            // Prepend IV to ciphertext before Base64-encoding
            byte[] combined = new byte[IV_LENGTH + encrypted.length];
            System.arraycopy(iv,        0, combined, 0,         IV_LENGTH);
            System.arraycopy(encrypted, 0, combined, IV_LENGTH, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new RuntimeException("Encryption failed", e);
        }
    }

    public String decrypt(String ciphertext) {
        try {
            byte[] combined  = Base64.getDecoder().decode(ciphertext);
            byte[] iv        = new byte[IV_LENGTH];
            byte[] encrypted = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, 0,         iv,        0, IV_LENGTH);
            System.arraycopy(combined, IV_LENGTH, encrypted, 0, encrypted.length);

            byte[]  key    = deriveKey(props.getEncryptionKey());
            Cipher  cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE,
                        new SecretKeySpec(key, "AES"),
                        new IvParameterSpec(iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException("Decryption failed", e);
        }
    }

    /** Pads or truncates the key string to exactly 32 bytes for AES-256. */
    private byte[] deriveKey(String key) {
        byte[] raw    = key.getBytes(StandardCharsets.UTF_8);
        byte[] padded = new byte[KEY_LENGTH];
        System.arraycopy(raw, 0, padded, 0, Math.min(raw.length, KEY_LENGTH));
        return padded;
    }

    private byte[] generateIv() {
        byte[] iv = new byte[IV_LENGTH];
        new SecureRandom().nextBytes(iv);
        return iv;
    }
}
