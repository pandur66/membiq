package pt.layerone.membiq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.layerone.membiq.imports.ImportService;
import pt.layerone.membiq.invitation.InvitationService;
import pt.layerone.membiq.pass.PassLifecycle;

/** Hourly housekeeping: staged import rows and claim sessions do not outlive their purpose (spec §8.1, §13). */
@Component
class MaintenanceTasks {

	private static final Logger log = LoggerFactory.getLogger(MaintenanceTasks.class);

	private final ImportService imports;

	private final InvitationService invitations;

	private final PassLifecycle lifecycle;

	MaintenanceTasks(ImportService imports, InvitationService invitations, PassLifecycle lifecycle) {
		this.imports = imports;
		this.invitations = invitations;
		this.lifecycle = lifecycle;
	}

	/** Plan D13: expire overdue memberships and mirror member status in the wallets. Idempotent. */
	@Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT2M")
	void syncValidity() {
		try {
			PassLifecycle.Run run = this.lifecycle.runOnce();
			if (run.membersExpired() > 0 || run.passesSynced() > 0) {
				log.info("Validity sync: {} members expired, {} passes synchronised", run.membersExpired(),
						run.passesSynced());
			}
		}
		catch (RuntimeException ex) {
			log.error("Validity sync failed ({})", ex.getClass().getSimpleName());
		}
	}

	@Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
	void purge() {
		try {
			this.imports.purgeExpired();
			this.invitations.purgeClaimSessions();
		}
		catch (RuntimeException ex) {
			log.error("Maintenance failed ({})", ex.getClass().getSimpleName());
		}
	}

}
