package uk.gov.business.fundingdata.integration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
        // The usual key can carry the write role. The second key cannot, as a developer's cannot.
        registry.add("funding-data.token.write-keys", JwtAuthorisationHelper::writeKeyFingerprint);
    }

    // Before each test, so a test can change the data without affecting the next.
    @BeforeEach
    void loadExampleSchemes() {
        jdbcClient.sql("delete from schemes").update();
        jdbcClient.sql("delete from scheme_changes").update();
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

    /** A request with a token that can read. */
    protected WebTestClient.ResponseSpec get(String uri) {
        return webTestClient.get().uri(uri).headers(setAuthorisation()).exchange();
    }

    protected WebTestClient.ResponseSpec getWithToken(String uri, String token) {
        return webTestClient
                .get()
                .uri(uri)
                .headers(headers -> headers.setBearerAuth(token))
                .exchange();
    }

    /** Checks a response is an error in the problem format, with this status and title. */
    protected static WebTestClient.BodyContentSpec expectProblem(
            WebTestClient.ResponseSpec response, int status, String title) {
        return response.expectStatus()
                .isEqualTo(status)
                .expectHeader()
                .contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("type")
                .isEqualTo("about:blank")
                .jsonPath("title")
                .isEqualTo(title)
                .jsonPath("status")
                .isEqualTo(status);
    }

    /** The checks every protected endpoint must pass. Call it from the security tests of each endpoint. */
    protected void assertSecured(String uri) {
        var noToken = webTestClient
                .get()
                .uri(uri)
                .exchange()
                .expectHeader()
                .valueEquals("WWW-Authenticate", "Bearer")
                .expectHeader()
                .valueEquals("Cache-Control", "no-store");
        expectProblem(noToken, 401, "Token required")
                .jsonPath("detail")
                .isEqualTo("Send your token in the Authorization header, as the word Bearer followed by the token");

        // A valid token without the role: one with other roles, with an empty list, or with no list at all
        var withoutTheRole = List.of(
                JwtAuthorisationHelper.token().roles("BANANAS").sign(),
                JwtAuthorisationHelper.token().roles().sign(),
                JwtAuthorisationHelper.token().withoutRolesClaim().sign());
        for (var token : withoutTheRole) {
            var response = getWithToken(uri, token).expectHeader().valueEquals("Cache-Control", "no-store");
            expectProblem(response, 403, "Not allowed")
                    .jsonPath("detail")
                    .isEqualTo("The token does not have the role this needs");
        }

        // Tokens that are not valid
        var notValid = List.of(
                JwtAuthorisationHelper.token().expiresIn(Duration.ofMinutes(-5)).sign(),
                JwtAuthorisationHelper.token().withoutExpiry().sign(),
                JwtAuthorisationHelper.token()
                        .signedWith(JwtAuthorisationHelper.unknownKey())
                        .sign(),
                JwtAuthorisationHelper.token().issuer("someone-else").sign(),
                JwtAuthorisationHelper.token().audience("another-api").sign(),
                // The write role, from a key that is not allowed to carry it
                JwtAuthorisationHelper.token()
                        .roles(Roles.WRITE)
                        .signedWith(JwtAuthorisationHelper.secondKey())
                        .sign(),
                "not-a-token");
        for (var token : notValid) {
            var response = getWithToken(uri, token)
                    .expectHeader()
                    .valueEquals("WWW-Authenticate", "Bearer error=\"invalid_token\"");
            expectProblem(response, 401, "Token not recognised");
        }

        // Not sent as a Bearer token
        var basic = webTestClient
                .get()
                .uri(uri)
                .header(
                        "Authorization",
                        "Basic " + JwtAuthorisationHelper.token().sign())
                .exchange();
        expectProblem(basic, 401, "Token not recognised");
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
