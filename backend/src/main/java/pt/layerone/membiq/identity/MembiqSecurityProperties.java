package pt.layerone.membiq.identity;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Security settings ({@code membiq.security.*}).
 *
 * @param mfaRequired when true (default) every admin API call needs a completed TOTP factor; the production profile
 * refuses to start with false (plan D5)
 * @param mfaEncryptionKey base64 of 32 bytes, used to encrypt TOTP secrets at rest
 * @param publicBaseUrl origin used to build links in emails (token goes in the URL fragment)
 */
@ConfigurationProperties("membiq.security")
public record MembiqSecurityProperties(@DefaultValue("true") boolean mfaRequired,
		@DefaultValue("5") int maxFailedAttempts, @DefaultValue("15m") Duration lockoutDuration,
		@DefaultValue("30m") Duration passwordResetTtl, @DefaultValue("72h") Duration inviteTtl,
		@DefaultValue("") String mfaEncryptionKey,
		@DefaultValue("http://localhost:5173") String publicBaseUrl) {
}
