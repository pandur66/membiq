package pt.layerone.membiq.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import pt.layerone.membiq.AbstractIntegrationTest;
import pt.layerone.membiq.identity.Role;
import pt.layerone.membiq.mail.EmailSendException;
import tools.jackson.databind.JsonNode;

/** Outbox worker (spec §6.6): locking, retries with backoff, permanent failures, visibility, no duplicate sends. */
class OutboxWorkerIntegrationTests extends AbstractIntegrationTest {

	private Org org;

	private MockHttpSession session;

	@BeforeEach
	void setUp() throws Exception {
		this.org = newOrg();
		this.session = fullSession(newUser(this.org, Role.ADMIN)).session();
		this.mail.clear();
	}

	@AfterEach
	void restoreSender() {
		this.mail.failWith(null);
	}

	private record Member(UUID id, String email) {
	}

	private Member member() throws Exception {
		String email = "m-" + UUID.randomUUID() + "@example.test";
		String id = body(postJson("/api/v1/admin/members", Map.of("membershipNumber", "W" + UUID.randomUUID().toString().substring(0, 8),
				"firstName", "Rui", "lastName", "Costa", "email", email), this.session).andExpect(status().isCreated())).get("id").asString();
		return new Member(UUID.fromString(id), email);
	}

	private UUID queue(Member m) throws Exception {
		postJson("/api/v1/admin/invitations", Map.of("memberIds", List.of(m.id().toString())), this.session).andExpect(status().isAccepted());
		return this.jdbc.sql("select id from outbox_job where organization_id = :o and member_id = :m order by created_at desc limit 1")
			.param("o", this.org.id()).param("m", m.id()).query(UUID.class).single();
	}

	private String jobStatus(UUID id) {
		return this.jdbc.sql("select status from outbox_job where id = :id").param("id", id).query(String.class).single();
	}

	private String lastError(UUID id) {
		return this.jdbc.sql("select last_error_code from outbox_job where id = :id").param("id", id).query(String.class).optional().orElse(null);
	}

	private int attempts(UUID id) {
		return this.jdbc.sql("select attempt_count from outbox_job where id = :id").param("id", id).query(Integer.class).single();
	}

	private long pendingInvitations(Member m) {
		return count("select count(*) from invitation where member_id = ? and status = 'PENDING'", m.id());
	}

	@Test
	void aSuccessfulSendIsRecordedWithTheProviderMessageId() throws Exception {
		Member m = member();
		UUID job = queue(m);
		drainOutbox();
		assertThat(jobStatus(job)).isEqualTo("COMPLETED");
		var delivery = this.jdbc.sql("select outcome, provider_message_id, attempt_no, template from email_delivery where outbox_job_id = :j")
			.param("j", job).query((rs, n) -> rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getInt(3) + "|" + rs.getString(4)).list();
		assertThat(delivery).hasSize(1);
		assertThat(delivery.get(0)).startsWith("SENT|fake-").endsWith("|1|MEMBER_INVITATION");
		// The history never stores the recipient address.
		assertThat(count("select count(*) from email_delivery where outbox_job_id = ? and (provider_message_id like '%@%' or error_code like '%@%')", job)).isZero();
	}

	@Test
	void transientFailuresAreRetriedWithExponentialBackoffAndTheFailedLinkIsRevoked() throws Exception {
		Member m = member();
		UUID job = queue(m);
		this.mail.failWith(new EmailSendException("PROVIDER_TIMEOUT", false));
		this.outboxWorker.runOnce();
		assertThat(jobStatus(job)).isEqualTo("QUEUED");
		assertThat(lastError(job)).isEqualTo("PROVIDER_TIMEOUT");
		assertThat(attempts(job)).isEqualTo(1);
		assertThat(pendingInvitations(m)).as("a link that was never delivered must not stay valid").isZero();

		this.outboxWorker.runOnce(); // not due yet: backoff is 1 minute
		assertThat(attempts(job)).isEqualTo(1);
		this.clock.advance(Duration.ofSeconds(61));
		this.outboxWorker.runOnce();
		assertThat(attempts(job)).isEqualTo(2);
		this.clock.advance(Duration.ofSeconds(100)); // second backoff is 2 minutes
		this.outboxWorker.runOnce();
		assertThat(attempts(job)).isEqualTo(2);
		this.clock.advance(Duration.ofSeconds(30));
		this.mail.failWith(null);
		this.outboxWorker.runOnce();
		assertThat(jobStatus(job)).isEqualTo("COMPLETED");
		assertThat(attempts(job)).isEqualTo(3);
		assertThat(this.mail.sent().stream().filter((e) -> e.to().equals(m.email()))).hasSize(1);
		assertThat(pendingInvitations(m)).isEqualTo(1);
		List<String> outcomes = this.jdbc.sql("select outcome from email_delivery where outbox_job_id = :j order by seq").param("j", job).query(String.class).list();
		assertThat(outcomes).containsExactly("FAILED_TRANSIENT", "FAILED_TRANSIENT", "SENT");
	}

	@Test
	void permanentFailuresStopImmediatelyAndAreVisibleToAdministratorsAndRetryable() throws Exception {
		Member m = member();
		UUID job = queue(m);
		this.mail.failWith(new EmailSendException("ADDRESS_REJECTED", true));
		this.outboxWorker.runOnce();
		assertThat(jobStatus(job)).isEqualTo("FAILED");
		assertThat(attempts(job)).isEqualTo(1);
		JsonNode history = body(getJson("/api/v1/admin/outbox?status=FAILED", this.session).andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1)));
		JsonNode item = history.get("items").get(0);
		assertThat(item.get("lastErrorCode").asString()).isEqualTo("ADDRESS_REJECTED");
		assertThat(item.get("memberName").asString()).isEqualTo("Rui Costa");
		assertThat(item.get("attempts").get(0).get("outcome").asString()).isEqualTo("FAILED_PERMANENT");
		assertThat(item.toString()).doesNotContain("@");

		this.clock.advance(Duration.ofHours(2));
		this.outboxWorker.runOnce();
		assertThat(attempts(job)).as("FAILED jobs are never picked up again").isEqualTo(1);

		// Administrator retry after the provider problem is fixed.
		this.mail.failWith(null);
		postJson("/api/v1/admin/outbox/" + job + "/retry", Map.of(), this.session).andExpect(status().isNoContent());
		assertThat(auditCount(this.org.id(), "OUTBOX_JOB_RETRIED")).isEqualTo(1);
		drainOutbox();
		assertThat(jobStatus(job)).isEqualTo("COMPLETED");
		postJson("/api/v1/admin/outbox/" + job + "/retry", Map.of(), this.session).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("NOT_FAILED"));
	}

	@Test
	void afterTheMaximumNumberOfAttemptsTheJobIsFailed() throws Exception {
		Member m = member();
		UUID job = queue(m);
		this.mail.failWith(new EmailSendException("PROVIDER_UNAVAILABLE", false));
		for (int i = 0; i < 6; i++) {
			this.outboxWorker.runOnce();
			this.clock.advance(Duration.ofHours(2));
		}
		assertThat(jobStatus(job)).isEqualTo("FAILED");
		assertThat(lastError(job)).isEqualTo("PROVIDER_UNAVAILABLE");
		assertThat(attempts(job)).isEqualTo(6);
	}

	@Test
	void aMemberWhoStoppedBeingEligibleBeforeSendingGetsNoEmail() throws Exception {
		Member m = member();
		UUID job = queue(m);
		postJson("/api/v1/admin/members/" + m.id() + "/suspend", Map.of(), this.session).andExpect(status().isOk());
		drainOutbox();
		assertThat(jobStatus(job)).isEqualTo("FAILED");
		assertThat(lastError(job)).isEqualTo("MEMBER_NOT_ELIGIBLE");
		assertThat(this.mail.sent().stream().filter((e) -> e.to().equals(m.email()))).isEmpty();
		assertThat(count("select count(*) from invitation where member_id = ?", m.id())).isZero();
	}

	@Test
	void concurrentWorkersClaimDisjointJobsSoNobodyIsEmailedTwice() throws Exception {
		List<Member> members = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			members.add(member());
		}
		postJson("/api/v1/admin/invitations", Map.of("memberIds", members.stream().map((m) -> m.id().toString()).toList()), this.session)
			.andExpect(status().isAccepted()).andExpect(jsonPath("$.queued").value(25));
		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			List<Callable<Integer>> workers = new ArrayList<>();
			for (int i = 0; i < 4; i++) {
				workers.add(() -> {
					int total = 0;
					for (int n; (n = this.outboxWorker.runOnce()) > 0;) {
						total += n;
					}
					return total;
				});
			}
			for (Future<Integer> f : pool.invokeAll(workers)) {
				f.get();
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(count("select count(*) from outbox_job where organization_id = ? and status = 'COMPLETED' and attempt_count = 1", this.org.id())).isEqualTo(25);
		assertThat(count("select count(*) from email_delivery where organization_id = ? and outcome = 'SENT'", this.org.id())).isEqualTo(25);
		for (Member m : members) {
			assertThat(this.mail.sent().stream().filter((e) -> e.to().equals(m.email()))).as("one email per member").hasSize(1);
			assertThat(pendingInvitations(m)).isEqualTo(1);
		}
	}

	@Test
	void anAbandonedJobIsTakenOverAfterTheLockTimeoutButNotBefore() throws Exception {
		Member m = member();
		UUID job = queue(m);
		this.jdbc.sql("update outbox_job set status = 'PROCESSING', locked_at = :t, attempt_count = 1 where id = :id")
			.param("t", pt.layerone.membiq.common.Db.ts(this.clock.instant())).param("id", job).update();
		this.clock.advance(Duration.ofMinutes(5));
		drainOutbox();
		assertThat(jobStatus(job)).isEqualTo("PROCESSING");
		this.clock.advance(Duration.ofMinutes(6));
		drainOutbox();
		assertThat(jobStatus(job)).isEqualTo("COMPLETED");
		assertThat(attempts(job)).isEqualTo(2);
	}

	@Test
	void anotherOrganisationCannotRetryOrSeeMyJobs() throws Exception {
		Member m = member();
		UUID job = queue(m);
		this.mail.failWith(new EmailSendException("ADDRESS_REJECTED", true));
		this.outboxWorker.runOnce();
		Org other = newOrg();
		MockHttpSession otherSession = fullSession(newUser(other, Role.OWNER)).session();
		postJson("/api/v1/admin/outbox/" + job + "/retry", Map.of(), otherSession).andExpect(status().isNotFound());
		postJson("/api/v1/admin/outbox/" + UUID.randomUUID() + "/retry", Map.of(), otherSession).andExpect(status().isNotFound());
		getJson("/api/v1/admin/outbox", otherSession).andExpect(jsonPath("$.totalItems").value(0));
		assertThat(jobStatus(job)).isEqualTo("FAILED");
		getJson("/api/v1/admin/outbox?status=BOGUS", this.session).andExpect(status().isBadRequest());
	}

}
