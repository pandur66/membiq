package pt.layerone.membiq.member;

import java.util.UUID;

/**
 * Published (inside the transaction) when a member's email address changes, so links sent to the old address can be
 * revoked (invitation module). Carries identifiers only.
 */
public record MemberEmailChanged(UUID organizationId, UUID memberId) {
}
