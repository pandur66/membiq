package pt.layerone.membiq.imports;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * CSV import limits ({@code membiq.import.*}). {@code maxBytes} must not exceed {@code spring.servlet.multipart.max-file-size}.
 *
 * @param maxRows maximum data rows per file (header excluded)
 * @param previewTtl how long a preview (and its staged rows) can be committed before it expires
 */
@ConfigurationProperties("membiq.import")
public record ImportProperties(@DefaultValue("2000") int maxRows, @DefaultValue("1048576") long maxBytes,
		@DefaultValue("2h") Duration previewTtl) {
}
