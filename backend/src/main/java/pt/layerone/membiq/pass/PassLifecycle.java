package pt.layerone.membiq.pass;

import org.springframework.stereotype.Component;
import pt.layerone.membiq.member.MemberService;

/**
 * Plan D13: one idempotent run that expires members whose {@code valid_until} has passed and mirrors member status in
 * the wallets. Scheduled from {@code MaintenanceTasks}; tests call {@link #runOnce()}. Validation itself never waits
 * for this job: it evaluates the dates on every scan.
 */
@Component
public class PassLifecycle {

	public record Run(int membersExpired, int passesSynced) {
	}

	private final MemberService members;

	private final PassService passes;

	PassLifecycle(MemberService members, PassService passes) {
		this.members = members;
		this.passes = passes;
	}

	public Run runOnce() {
		int expired = this.members.expireOverdue();
		int synced = this.passes.syncStates();
		return new Run(expired, synced);
	}

}
