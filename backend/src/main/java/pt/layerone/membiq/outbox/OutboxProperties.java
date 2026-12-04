package pt.layerone.membiq.outbox;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Outbox worker settings ({@code membiq.outbox.*}). Backoff for attempt n is {@code baseBackoff * 2^(n-1)}, capped at
 * {@code maxBackoff}; after {@code maxAttempts} the job is FAILED and visible to administrators.
 *
 * @param lockTimeout a PROCESSING job older than this is considered abandoned (crashed instance) and is re-claimed
 */
@ConfigurationProperties("membiq.outbox")
public record OutboxProperties(@DefaultValue("10") int batchSize, @DefaultValue("6") int maxAttempts,
		@DefaultValue("1m") Duration baseBackoff, @DefaultValue("1h") Duration maxBackoff,
		@DefaultValue("10m") Duration lockTimeout) {
}
