package uk.gov.business.fundingdata.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKey;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.secondKeyFingerprint;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.constants.Roles;

/**
 * The write role counts only in a token signed with a key that is allowed to carry it (application ADR-008,
 * decision 10).
 *
 * <p>The API has two keys in these tests. The usual one is on the list of write keys, as the key that signs
 * the staff website's token is. The second is not, as a developer's is not.
 */
@DisplayName("The write role")
@ExtendWith(OutputCaptureExtension.class)
class WriteRoleTest extends IntegrationTestBase {

    private static final String WRITE_REFUSED_LOGGER = "uk.gov.business.fundingdata.config.WriteKeyValidator";

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void tokenWithTheWriteRoleFromKeyOnTheListCanAlsoRead() {
        for (var roles : List.of(new String[] {Roles.WRITE}, new String[] {"ROLE_" + Roles.WRITE})) {
            String token = token().roles(roles).sign();

            getWithToken("/v1/schemes", token).expectStatus().isOk();
            getWithToken("/v1/schemes/example-growth-loan", token)
                    .expectStatus()
                    .isOk();
            getWithToken("/v1/lists", token).expectStatus().isOk();
        }
    }

    @Test
    void tokenWithTheWriteRoleFromAnyOtherKeyIsRefusedAsNotRecognised() {
        var waysToCarryTheWriteRole = List.of(
                new String[] {Roles.WRITE},
                new String[] {"ROLE_" + Roles.WRITE},
                new String[] {Roles.READ, Roles.WRITE},
                new String[] {Roles.WRITE, Roles.READ});
        for (var roles : waysToCarryTheWriteRole) {
            String token = token().roles(roles).signedWith(secondKey()).sign();

            for (var uri : List.of("/v1/schemes", "/v1/lists")) {
                var response = getWithToken(uri, token)
                        .expectHeader()
                        .valueEquals("WWW-Authenticate", "Bearer error=\"invalid_token\"");
                // The answer does not say why, as for any other token that is refused.
                expectProblem(response, 401, "Token not recognised")
                        .jsonPath("detail")
                        .doesNotExist();
            }
        }
    }

    @Test
    void keyThatCannotCarryTheWriteRoleCanStillRead() {
        getWithToken("/v1/schemes", token().signedWith(secondKey()).sign())
                .expectStatus()
                .isOk();
    }

    @Test
    void refusalIsLoggedWithTheKeyTheClientAndTheTokensIdentifierButNeverTheToken(CapturedOutput output) {
        String token = token().roles(Roles.WRITE).signedWith(secondKey()).sign();
        webTestClient
                .get()
                .uri("/v1/schemes")
                .header("Authorization", "Bearer " + token)
                .header("X-Request-Id", "write-role-refused")
                .exchange()
                .expectStatus()
                .isUnauthorized();

        List<JsonNode> lines = refusals(output, "write-role-refused");
        assertThat(lines).hasSize(1);
        JsonNode line = lines.getFirst();
        assertThat(line.at("/log/level").asString()).isEqualTo("WARN");
        assertThat(line.at("/labels/key_fingerprint").asString()).isEqualTo(secondKeyFingerprint());
        assertThat(line.at("/user/name").asString()).isEqualTo("find-funding");
        assertThat(line.at("/token/id").asString()).isEqualTo(identifier(token));
        assertThat(output.getAll()).doesNotContain(token);
    }

    @Test
    void acceptedWriteTokenIsNotLoggedAsRefused(CapturedOutput output) {
        webTestClient
                .get()
                .uri("/v1/schemes")
                .header("Authorization", "Bearer " + token().roles(Roles.WRITE).sign())
                .header("X-Request-Id", "write-role-accepted")
                .exchange()
                .expectStatus()
                .isOk();

        assertThat(refusals(output, "write-role-accepted")).isEmpty();
    }

    // The lines that say a token with the write role was refused, for the request with this identifier. Such a
    // line is written while the request is being answered, so it is there by the time the test has its answer.
    private List<JsonNode> refusals(CapturedOutput output, String requestId) {
        return output.getOut()
                .lines()
                .filter(line -> line.startsWith("{"))
                .map(this::readOrNull)
                .filter(Objects::nonNull)
                .filter(line ->
                        WRITE_REFUSED_LOGGER.equals(line.at("/log/logger").asString()))
                .filter(line -> requestId.equals(line.at("/http/request/id").asString()))
                .toList();
    }

    // The token's own identifier (its jti), read from the token.
    private static String identifier(String token) {
        try {
            return SignedJWT.parse(token).getJWTClaimsSet().getJWTID();
        } catch (ParseException e) {
            throw new IllegalStateException("Could not read the token made for the test", e);
        }
    }

    private @Nullable JsonNode readOrNull(String line) {
        try {
            return jsonMapper.readTree(line);
        } catch (JacksonException _) {
            return null;
        }
    }
}
