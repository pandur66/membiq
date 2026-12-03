package pt.layerone.membiq.mfa;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;
import pt.layerone.membiq.identity.MembiqSecurityProperties;

/** AES-256-GCM for TOTP secrets at rest. The user id is bound as AAD so a ciphertext cannot be moved to another row. */
@Component
public class SecretCipher {

	private static final int IV_BYTES = 12;

	private final SecretKey key;

	private final SecureRandom random = new SecureRandom();

	SecretCipher(MembiqSecurityProperties properties) {
		String encoded = properties.mfaEncryptionKey();
		if (encoded == null || encoded.isBlank()) {
			throw new IllegalStateException("membiq.security.mfa-encryption-key (MEMBIQ_MFA_ENCRYPTION_KEY) is required");
		}
		byte[] raw = Base64.getDecoder().decode(encoded.strip());
		if (raw.length != 32) {
			throw new IllegalStateException("membiq.security.mfa-encryption-key must be base64 of exactly 32 bytes");
		}
		this.key = new SecretKeySpec(raw, "AES");
	}

	public byte[] encrypt(UUID userId, byte[] plaintext) {
		try {
			byte[] iv = new byte[IV_BYTES];
			this.random.nextBytes(iv);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, this.key, new GCMParameterSpec(128, iv));
			cipher.updateAAD(userId.toString().getBytes(StandardCharsets.UTF_8));
			byte[] ciphertext = cipher.doFinal(plaintext);
			return ByteBuffer.allocate(iv.length + ciphertext.length).put(iv).put(ciphertext).array();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Encryption failed", ex);
		}
	}

	public byte[] decrypt(UUID userId, byte[] stored) {
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, this.key, new GCMParameterSpec(128, stored, 0, IV_BYTES));
			cipher.updateAAD(userId.toString().getBytes(StandardCharsets.UTF_8));
			return cipher.doFinal(stored, IV_BYTES, stored.length - IV_BYTES);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Decryption failed", ex);
		}
	}

}
