package pt.layerone.membiq.pass;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pt.layerone.membiq.identity.CurrentUser;

/** Card state, revocation and reissue for one member. The organisation is the caller's own (from the session). */
@RestController
@RequestMapping("/api/v1/admin/members/{memberId}/passes")
class PassAdminController {

	private final PassService service;

	private final CurrentUser currentUser;

	PassAdminController(PassService service, CurrentUser currentUser) {
		this.service = service;
		this.currentUser = currentUser;
	}

	@GetMapping
	List<PassService.PassView> list(@PathVariable UUID memberId) {
		return this.service.passes(this.currentUser.require().organizationId(), memberId);
	}

	@PostMapping("/reissue")
	PassService.ReissueResult reissue(@PathVariable UUID memberId) {
		return this.service.reissue(this.currentUser.require(), memberId);
	}

	@PostMapping("/revoke")
	PassService.RevokeResult revoke(@PathVariable UUID memberId) {
		return this.service.revoke(this.currentUser.require(), memberId);
	}

}
