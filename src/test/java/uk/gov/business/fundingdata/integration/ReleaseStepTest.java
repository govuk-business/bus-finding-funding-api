package uk.gov.business.fundingdata.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import uk.gov.business.fundingdata.config.PostgresTestContainer;

/**
 * The release step brings the database up to date and serves nothing, so it must start without the public
 * key that tokens are checked with.
 */
@SpringBootTest(webEnvironment = WebEnvironment.NONE)
@ActiveProfiles({"test", "release"})
class ReleaseStepTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcClient jdbcClient;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        PostgresTestContainer.setupProperties(registry);
    }

    @Test
    void releaseStepStartsWithoutTokenPublicKeyAndRunsTheMigrations() {
        assertThat(context.getBeansOfType(SecurityFilterChain.class)).isEmpty();
        // It runs no tasks of its own, such as removing personal data.
        assertThat(context.getBeansOfType(ScheduledTaskHolder.class)).isEmpty();

        var migrations = jdbcClient
                .sql("select count(*) from flyway_schema_history where success")
                .query(Integer.class)
                .single();
        assertThat(migrations).isPositive();
    }
}
