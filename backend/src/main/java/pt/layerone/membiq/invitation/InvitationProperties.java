package pt.layerone.membiq.invitation;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Member invitation settings ({@code membiq.invitations.*}).
 *
 * @param ttl validity of an invitation link (spec §4.3: default 72 hours)
 * @param claimSessionTtl lifetime of the claim session created when the link is opened (plan D9)
 */
@ConfigurationProperties("membiq.invitations")
public record InvitationProperties(@DefaultValue("72h") Duration ttl, @DefaultValue("30m") Duration claimSessionTtl) {
}
