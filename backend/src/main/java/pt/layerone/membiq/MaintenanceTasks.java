package pt.layerone.membiq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.layerone.membiq.imports.ImportService;
import pt.layerone.membiq.invitation.InvitationService;

/** Hourly housekeeping: staged import rows and claim sessions do not outlive their purpose (spec §8.1, §13). */
@Component
class MaintenanceTasks {

	private static final Logger log = LoggerFactory.getLogger(MaintenanceTasks.class);

	private final ImportService imports;

	private final InvitationService invitations;

	MaintenanceTasks(ImportService imports, InvitationService invitations) {
		this.imports = imports;
		this.invitations = invitations;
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
