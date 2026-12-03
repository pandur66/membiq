package pt.layerone.membiq.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.layerone.membiq.AbstractIntegrationTest;

class AuditServiceTests extends AbstractIntegrationTest {

	@Autowired
	AuditService audit;

	@Test
	void metadataKeysAreAllowlisted() {
		Org org = newOrg();
		for (String forbidden : new String[] { "password", "token", "email", "code", "secret", "reason" }) {
			assertThatThrownBy(() -> audit.record(org.id(), null, "X", "USER", UUID.randomUUID(), Map.of(forbidden, "v")))
				.isInstanceOf(IllegalArgumentException.class);
		}
		assertThat(auditCount(org.id(), "X")).isZero();
	}

	@Test
	void allowedMetadataIsStoredAndPagedPerOrganisation() {
		Org org = newOrg();
		for (int i = 0; i < 3; i++) {
			audit.record(org.id(), null, "TEST_" + i, "USER", UUID.randomUUID(), Map.of("outcome", "OK"));
		}
		var page = audit.list(org.id(), 0, 2);
		assertThat(page.totalItems()).isEqualTo(3);
		assertThat(page.totalPages()).isEqualTo(2);
		assertThat(page.items()).hasSize(2);
		assertThat(page.items().get(0).metadata()).containsEntry("outcome", "OK");
		assertThat(audit.list(newOrg().id(), 0, 10).totalItems()).isZero();
	}

}
