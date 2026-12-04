package pt.layerone.membiq.invitation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public final class InvitationDtos {

	private InvitationDtos() {
	}

	public record InviteRequest(
			@NotEmpty(message = "Selecione pelo menos um associado.") @Size(max = 500, message = "No máximo 500 associados de cada vez.") List<UUID> memberIds) {
	}

	public record Skipped(UUID memberId, String reason) {
	}

	/** {@code reason} is one of NOT_FOUND, NOT_ACTIVE, NO_EMAIL, ALREADY_QUEUED. */
	public record InviteResult(int queued, List<Skipped> skipped) {
	}

	public record InvitationRow(UUID memberId, String membershipNumber, String firstName, String lastName,
			String memberStatus, boolean hasEmail, String state, Instant expiresAt, Instant lastSentAt) {
	}

	public record ConsumeRequest(@NotBlank(message = "Indique a ligação.") @Size(max = 200) String token) {
	}

	/** Public: no email, no internal ids, and the membership number only masked (plan D18). */
	public record ClaimPreview(String organizationName, String primaryColor, String memberDisplayName,
			String membershipNumberMasked, LocalDate validUntil, Instant sessionExpiresAt) {
	}

	public record RequestLinkRequest(@NotBlank @Size(max = 80) String organizationSlug,
			@NotBlank @Size(max = 64) String membershipNumber, @NotBlank @Size(max = 254) String email) {
	}

}
