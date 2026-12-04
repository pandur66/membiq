package pt.layerone.membiq;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "membiq.scheduling.enabled=false")
class MembiqApplicationTests {

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void flywayAppliedBaselineMigrationSuccessfully() {
		List<Map<String, Object>> rows = jdbc.queryForList(
				"select version, success from flyway_schema_history where version = '1'");
		assertThat(rows).hasSize(1);
		assertThat(rows.get(0).get("success")).isEqualTo(true);
	}

	@Test
	void baselineTableIsPopulated() {
		String value = jdbc.queryForObject("select value from platform_info where key = 'schema_baseline'", String.class);
		assertThat(value).isEqualTo("M0");
	}

}
