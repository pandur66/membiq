package pt.layerone.membiq.member;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The single rule for "is this membership valid right now" (plan D13). Used by the public validation endpoint, which
 * evaluates it at request time, and mirrored in SQL by the expiry job. Dates are evaluated in the organisation's time
 * zone: {@code valid_until} is the last valid day (inclusive).
 */
public final class MembershipValidity {

	private MembershipValidity() {
	}

	public static boolean isValid(MembershipStatus status, LocalDate validFrom, LocalDate validUntil,
			boolean organisationActive, ZoneId zone, Instant now) {
		if (!organisationActive || status != MembershipStatus.ACTIVE) {
			return false;
		}
		LocalDate today = now.atZone(zone).toLocalDate();
		return (validFrom == null || !today.isBefore(validFrom)) && (validUntil == null || !today.isAfter(validUntil));
	}

}
