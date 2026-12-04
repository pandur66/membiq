package pt.layerone.membiq.invitation;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.audit.Page;
import pt.layerone.membiq.common.ApiException;
import pt.layerone.membiq.identity.CurrentUser;
import pt.layerone.membiq.invitation.InvitationDtos.InvitationRow;
import pt.layerone.membiq.invitation.InvitationDtos.InviteRequest;
import pt.layerone.membiq.invitation.InvitationDtos.InviteResult;

/** SPECIFICATION.md §9.3 and §4.3. The organisation is the caller's own, taken from the session. */
@RestController
@RequestMapping("/api/v1/admin")
class InvitationController {

	private static final Pattern STATE = Pattern
		.compile("NOT_INVITED|QUEUED|PENDING|CONSUMED|EXPIRED|REVOKED|FAILED");

	private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{8,64}");

	private final InvitationService service;

	private final CurrentUser currentUser;

	InvitationController(InvitationService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	@GetMapping("/invitations")
	Page<InvitationRow> list(@RequestParam(required = false) @Size(max = 100) String q,
			@RequestParam(required = false) String state, @RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
		if (state != null && !STATE.matcher(state).matches()) {
			throw ApiException.badRequest("VALIDATION_ERROR", "Estado de convite desconhecido.");
		}
		return this.service.list(this.currentUser.require().organizationId(), q, state, page, size);
	}

	@PostMapping("/invitations")
	@ResponseStatus(HttpStatus.ACCEPTED)
	InviteResult invite(@Valid @RequestBody InviteRequest request,
			@RequestHeader(value = "Idempotency-Key", required = false) String key) {
		return this.service.invite(this.currentUser.require(), request.memberIds(), validKey(key));
	}

	@PostMapping("/members/{memberId}/invite")
	@ResponseStatus(HttpStatus.ACCEPTED)
	InviteResult inviteOne(@PathVariable UUID memberId,
			@RequestHeader(value = "Idempotency-Key", required = false) String key) {
		InviteResult result = this.service.invite(this.currentUser.require(), List.of(memberId), validKey(key));
		if (result.skipped().stream().anyMatch((s) -> s.reason().equals("NOT_FOUND"))) {
			throw ApiException.notFound("Associado"); // other tenants' members look exactly like missing ones
		}
		return result;
	}

	private static String validKey(String key) {
		if (key != null && !KEY.matcher(key).matches()) {
			throw ApiException.badRequest("VALIDATION_ERROR", "Idempotency-Key inválida.");
		}
		return key;
	}

}
