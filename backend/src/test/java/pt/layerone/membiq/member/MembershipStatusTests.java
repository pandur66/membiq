package pt.layerone.membiq.member;

import static org.assertj.core.api.Assertions.assertThat;
import static pt.layerone.membiq.member.MembershipStatus.ACTIVE;
import static pt.layerone.membiq.member.MembershipStatus.EXPIRED;
import static pt.layerone.membiq.member.MembershipStatus.SUSPENDED;
import static pt.layerone.membiq.member.MembershipStatus.TERMINATED;

import org.junit.jupiter.api.Test;

class MembershipStatusTests {

	@Test
	void transitionTableIsExactlyAsDocumented() {
		boolean[][] allowed = {
				// to:   ACTIVE SUSPENDED EXPIRED TERMINATED
				/* ACTIVE     */ { false, true, true, true },
				/* SUSPENDED  */ { true, false, true, true },
				/* EXPIRED    */ { true, false, false, true },
				/* TERMINATED */ { true, false, false, false } };
		MembershipStatus[] all = MembershipStatus.values();
		assertThat(all).containsExactly(ACTIVE, SUSPENDED, EXPIRED, TERMINATED);
		for (int from = 0; from < all.length; from++) {
			for (int to = 0; to < all.length; to++) {
				assertThat(all[from].canTransitionTo(all[to])).as(all[from] + " -> " + all[to]).isEqualTo(allowed[from][to]);
			}
		}
	}

	@Test
	void onlyReinstatingATerminatedMemberRequiresAReason() {
		assertThat(TERMINATED.requiresReasonTo(ACTIVE)).isTrue();
		assertThat(EXPIRED.requiresReasonTo(ACTIVE)).isFalse();
		assertThat(SUSPENDED.requiresReasonTo(ACTIVE)).isFalse();
		assertThat(ACTIVE.requiresReasonTo(TERMINATED)).isFalse();
	}

}
