package pt.layerone.membiq.identity;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Production profile guard (plan D5): the application refuses to start with MFA switched off or insecure links. */
@Component
@Profile("prod")
class ProductionGuard {

	private final MembiqSecurityProperties properties;

	ProductionGuard(MembiqSecurityProperties properties) {
		this.properties = properties;
	}

	@PostConstruct
	void verify() {
		if (!this.properties.mfaRequired()) {
			throw new IllegalStateException("membiq.security.mfa-required must be true in the prod profile");
		}
		if (!this.properties.publicBaseUrl().startsWith("https://")) {
			throw new IllegalStateException("membiq.security.public-base-url must be https:// in the prod profile");
		}
	}

}
