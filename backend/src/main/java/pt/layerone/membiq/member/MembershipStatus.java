package pt.layerone.membiq.member;

import java.util.Set;

/**
 * Membership lifecycle (SPECIFICATION.md §5.3). EXPIRED is normally set by the scheduled job ({@code PassLifecycle}, plan D13) when {@code valid_until} has
 * passed; an administrator can also set it. TERMINATED members can be reinstated, which requires a reason.
 */
public enum MembershipStatus {

	ACTIVE, SUSPENDED, EXPIRED, TERMINATED;

	public boolean canTransitionTo(MembershipStatus target) {
		return allowedTargets().contains(target);
	}

	private Set<MembershipStatus> allowedTargets() {
		return switch (this) {
			case ACTIVE -> Set.of(SUSPENDED, EXPIRED, TERMINATED);
			case SUSPENDED -> Set.of(ACTIVE, EXPIRED, TERMINATED);
			case EXPIRED -> Set.of(ACTIVE, TERMINATED);
			case TERMINATED -> Set.of(ACTIVE);
		};
	}

	public boolean requiresReasonTo(MembershipStatus target) {
		return this == TERMINATED && target == ACTIVE;
	}

}
