package uk.gov.business.fundingdata.integration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import uk.gov.business.fundingdata.config.PostgresTestContainer;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.helper.JwtAuthorisationHelper;

/**
 * Starts the whole API on a free port, with a real database holding the made-up example schemes, so tests
 * call it over HTTP as a client would.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    @Autowired
    protected WebTestClient webTestClient;

    @Autowired
    protected JdbcClient jdbcClient;

    @Autowired
    private DataSource dataSource;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        PostgresTestContainer.setupProperties(registry);
        registry.add("funding-data.token.public-key", JwtAuthorisationHelper::publicKeysPem);
    }

    // Before each test, so a test can change the data without affecting the next.
    @BeforeEach
    void loadExampleSchemes() {
        jdbcClient.sql("delete from schemes").update();
        new ResourceDatabasePopulator(new ClassPathResource("db/example-schemes.sql")).execute(dataSource);
    }

    /** Sends a token with the role that allows reading. */
    protected Consumer<HttpHeaders> setAuthorisation() {
        return JwtAuthorisationHelper.setAuthorisation(Roles.READ);
    }

    /** Sends a token with these roles and no others. */
    protected Consumer<HttpHeaders> setAuthorisation(String... roles) {
        return JwtAuthorisationHelper.setAuthorisation(roles);
    }

    /** The contents of a file in {@code src/test/resources}, for example {@code /expected/schemes.json}. */
    protected String resource(String name) {
        try (var file = getClass().getResourceAsStream(name)) {
            if (file == null) {
                throw new IllegalArgumentException("There is no test resource " + name);
            }
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
