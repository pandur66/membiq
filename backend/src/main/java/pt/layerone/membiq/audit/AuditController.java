package pt.layerone.membiq.audit;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.identity.CurrentUser;

@RestController
@RequestMapping("/api/v1/admin/audit-events")
class AuditController {

	private final AuditService audit;

	private final CurrentUser currentUser;

	AuditController(AuditService audit, CurrentUser currentUser) {
		this.audit = audit;
		this.currentUser = currentUser;
	}

	/** Restricted to OWNER (spec §14.1: audit/activity is restricted). Organisation comes from the session. */
	@GetMapping
	@PreAuthorize("hasRole('OWNER')")
	Page<AuditService.AuditEventView> list(@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
		return this.audit.list(this.currentUser.require().organizationId(), page, size);
	}

}
