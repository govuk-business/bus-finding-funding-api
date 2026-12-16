package uk.gov.business.fundingdata.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.business.fundingdata.helper.JwtAuthorisationHelper.token;

import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.config.RequestLogFilter;
import uk.gov.business.fundingdata.constants.Roles;

@DisplayName("The request log")
@ExtendWith(OutputCaptureExtension.class)
class RequestLogTest extends IntegrationTestBase {

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void logsEachRequestWithTheClientFromItsTokenButNeverTheToken(CapturedOutput output) {
        String token = token().sign();
        webTestClient
                .get()
                .uri("/v1/schemes?type=loan")
                .header("Authorization", "Bearer " + token)
                .header("X-Request-Id", "logged-with-client")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals("X-Request-Id", "logged-with-client");

        JsonNode line = requestLine(output, "logged-with-client");
        assertThat(line.at("/http/request/method").asString()).isEqualTo("GET");
        assertThat(line.at("/url/path").asString()).isEqualTo("/v1/schemes");
        assertThat(line.at("/url/query").asString()).isEqualTo("type=loan");
        assertThat(line.at("/http/response/status_code").asInt()).isEqualTo(200);
        assertThat(line.at("/event/duration").asLong()).isPositive();
        assertThat(line.at("/user/name").asString()).isEqualTo("find-funding");
        assertThat(line.at("/token/id").asString()).isNotBlank();
        assertThat(line.at("/message").asString()).startsWith("GET /v1/schemes 200 in ");

        assertThat(output.getAll()).doesNotContain(token);
    }

    @Test
    void tokenSentInTheAddressByMistakeIsNotLogged(CapturedOutput output) {
        String token = token().sign();
        webTestClient
                .get()
                .uri("/v1/schemes?type=loan&access_token=" + token)
                .header("X-Request-Id", "token-in-address")
                .exchange()
                .expectStatus()
                // Only the Authorization header is read for a token, so this request has none.
                .isUnauthorized();

        JsonNode line = requestLine(output, "token-in-address");
        assertThat(line.at("/url/query").asString()).isEqualTo("type=loan");
        assertThat(line.at("/labels/query_parts_left_out").asInt()).isEqualTo(1);
        assertThat(output.getAll()).doesNotContain(token);
    }

    @Test
    void logsRequestWithoutValidTokenWithoutClient(CapturedOutput output) {
        webTestClient
                .get()
                .uri("/v1/schemes")
                .header("Authorization", "Bearer not-a-token")
                .header("X-Request-Id", "no-valid-token")
                .exchange()
                .expectStatus()
                .isUnauthorized();

        JsonNode line = requestLine(output, "no-valid-token");
        assertThat(line.at("/http/response/status_code").asInt()).isEqualTo(401);
        assertThat(line.has("user")).isFalse();
        assertThat(line.has("token")).isFalse();
    }

    @Test
    void logsClientOfTokenRefusedForItsRole(CapturedOutput output) {
        webTestClient
                .get()
                .uri("/v1/schemes")
                .header("Authorization", "Bearer " + token().roles("OTHER").sign())
                .header("X-Request-Id", "wrong-role")
                .exchange()
                .expectStatus()
                .isForbidden();

        JsonNode line = requestLine(output, "wrong-role");
        assertThat(line.at("/http/response/status_code").asInt()).isEqualTo(403);
        assertThat(line.at("/user/name").asString()).isEqualTo("find-funding");
    }

    // The person's email address is personal data. It is kept with the change, and nowhere else.
    @Test
    void neitherThePersonNorTheSchemeThatWasSentIsLogged(CapturedOutput output) {
        String scheme = """
                {"id": "logged-grant", "type": "grant", "name": "Sent-name", "provider": "Example",
                 "summary": "Example", "url": "https://www.example.com", "status": "%s", "checkedOn": "2026-12-01",
                 "eligibility": ["Example"], "origin": {"kind": "entered-by-hand"}}""";
        // Added, refused because it is already there, refused for a mistake, and refused as it is not JSON
        addScheme("add-logged", "sent.person@dsit.gov.uk", scheme.formatted("open"), 201);
        addScheme("exists-logged", "sent.person@dsit.gov.uk", scheme.formatted("open"), 409);
        addScheme("wrong-logged", "sent.person@dsit.gov.uk", scheme.formatted("sent-status"), 400);
        addScheme("broken-logged", "sent.person@dsit.gov.uk", "{\"name\": \"Sent-name\", sent-broken", 400);
        // Refused because the person is not an email address
        addScheme("person-logged", "sent.person at dsit", scheme.formatted("open"), 400);

        // The history sends the address back, which must not be logged either
        webTestClient
                .get()
                .uri("/v1/schemes/logged-grant/history")
                .headers(setAuthorisation(Roles.WRITE))
                .header("X-Request-Id", "history-logged")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("versions[0].person")
                .isEqualTo("sent.person@dsit.gov.uk");

        // Each line is written just after its response is sent, so wait for them all
        for (var id : List.of(
                "history-logged", "add-logged", "exists-logged", "wrong-logged", "broken-logged", "person-logged")) {
            requestLine(output, id);
        }
        assertThat(output.getAll())
                .doesNotContainIgnoringCase("sent.person")
                .doesNotContain("Sent-name", "sent-status", "sent-broken");
    }

    private void addScheme(String requestId, String person, String body, int status) {
        webTestClient
                .post()
                .uri("/v1/schemes")
                .headers(setAuthorisation(Roles.WRITE))
                .header("X-Changed-By", person)
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus()
                .isEqualTo(status);
    }

    @Test
    void replacesRequestIdThatIsNotPlainIdentifier(CapturedOutput output) {
        String sent = "id with spaces\",\"injected\":\"yes";
        String returned = webTestClient
                .get()
                .uri("/v1/schemes")
                .header("X-Request-Id", sent)
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .returnResult(String.class)
                .getResponseHeaders()
                .getFirst("X-Request-Id");

        assertThat(returned).isNotEqualTo(sent).matches("[0-9a-f-]{36}");
        assertThat(requestLine(output, returned).has("injected")).isFalse();
        assertThat(output.getAll()).doesNotContain("injected");
    }

    @Test
    void makesRequestIdWhenNoneIsSent(CapturedOutput output) {
        String returned = webTestClient
                .get()
                .uri("/info")
                .exchange()
                .expectStatus()
                .isOk()
                .returnResult(String.class)
                .getResponseHeaders()
                .getFirst("X-Request-Id");

        assertThat(returned).matches("[0-9a-f-]{36}");
        assertThat(requestLine(output, returned).at("/url/path").asString()).isEqualTo("/info");
    }

    @Test
    void doesNotLogTheCallersAddress(CapturedOutput output) {
        webTestClient
                .get()
                .uri("/info")
                .header("X-Request-Id", "no-address")
                .header("X-Forwarded-For", "203.0.113.7")
                .exchange()
                .expectStatus()
                .isOk();

        JsonNode line = requestLine(output, "no-address");
        assertThat(line.has("client")).isFalse();
        assertThat(line.has("source")).isFalse();
        assertThat(line.toString()).doesNotContain("127.0.0.1").doesNotContain("203.0.113.7");
    }

    @Test
    void doesNotLogHealthChecksThatPass(CapturedOutput output) {
        webTestClient
                .get()
                .uri("/health")
                .header("X-Request-Id", "health-check")
                .exchange()
                .expectStatus()
                .isOk();

        assertThat(requestLinesAfterAPause(output, "health-check")).isEmpty();
    }

    // The request log's line for the request with this identifier. There must be exactly one. The line is written
    // just after the response is sent, so it can arrive a moment after the test has its answer: wait for it.
    private JsonNode requestLine(CapturedOutput output, String requestId) {
        List<JsonNode> lines = requestLines(output, requestId);
        for (int waited = 0; lines.isEmpty() && waited < 2000; waited += 20) {
            pause(20);
            lines = requestLines(output, requestId);
        }
        assertThat(lines).as("request log lines for %s", requestId).hasSize(1);
        return lines.getFirst();
    }

    // Lines that should not be written: give them the same chance to arrive before looking.
    private List<JsonNode> requestLinesAfterAPause(CapturedOutput output, String requestId) {
        pause(500);
        return requestLines(output, requestId);
    }

    private List<JsonNode> requestLines(CapturedOutput output, String requestId) {
        return output.getOut()
                .lines()
                .filter(line -> line.startsWith("{"))
                .map(this::readOrNull)
                .filter(Objects::nonNull)
                .filter(line -> RequestLogFilter.class
                        .getName()
                        .equals(line.at("/log/logger").asString()))
                .filter(line -> requestId.equals(line.at("/http/request/id").asString()))
                .toList();
    }

    // A line still being written while the test looks is skipped, and found on the next look.
    private @Nullable JsonNode readOrNull(String line) {
        try {
            return jsonMapper.readTree(line);
        } catch (JacksonException _) {
            return null;
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
