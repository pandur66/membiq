package pt.layerone.membiq.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import pt.layerone.membiq.MutableClock;

class RateLimiterTests {

	private final MutableClock clock = new MutableClock();

	@Test
	void allowsTheBudgetThenRejectsWithRetryAfter() {
		RateLimiter limiter = new RateLimiter(3, Duration.ofMinutes(1), this.clock);
		for (int i = 0; i < 3; i++) {
			limiter.check("k");
		}
		assertThatThrownBy(() -> limiter.check("k")).isInstanceOfSatisfying(RateLimitExceededException.class,
				(ex) -> assertThat(ex.retryAfterSeconds()).isBetween(1L, 61L));
	}

	@Test
	void keysAreIndependentAndWindowsReset() {
		RateLimiter limiter = new RateLimiter(1, Duration.ofMinutes(1), this.clock);
		limiter.check("a");
		assertThatCode(() -> limiter.check("b")).doesNotThrowAnyException();
		assertThatThrownBy(() -> limiter.check("a")).isInstanceOf(RateLimitExceededException.class);
		this.clock.advance(Duration.ofSeconds(61));
		assertThatCode(() -> limiter.check("a")).doesNotThrowAnyException();
	}

}
