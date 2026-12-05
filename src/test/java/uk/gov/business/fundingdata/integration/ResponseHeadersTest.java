package uk.gov.business.fundingdata.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;

class ResponseHeadersTest extends IntegrationTestBase {

    @Test
    void searchEnginesAreAskedNotToListTheApi() {
        webTestClient
                .get()
                .uri("/robots.txt")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals("X-Robots-Tag", "noindex, nofollow")
                .expectBody(String.class)
                .isEqualTo("User-agent: *\nDisallow: /\n");
    }

    @Test
    void rootGoesToTheDocumentation() {
        webTestClient
                .get()
                .uri("/")
                .exchange()
                .expectStatus()
                .isFound()
                .expectHeader()
                .valueEquals("Location", "/docs");
    }

    @Test
    void schemeResponseCanBeCachedOnlyByTheClientThatAskedAndCannotBeReadByWebsite() {
        webTestClient
                .get()
                .uri("/v1/schemes")
                .headers(setAuthorisation())
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals("Cache-Control", "private, max-age=300")
                .expectHeader()
                .valueEquals("X-Robots-Tag", "noindex, nofollow")
                .expectHeader()
                .valueEquals("X-Content-Type-Options", "nosniff")
                .expectHeader()
                .valueEquals("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
                .expectHeader()
                .doesNotExist("Access-Control-Allow-Origin");
    }

    @Test
    void documentationPageCanLoadItsOwnScriptsAndStylesAndNothingElse() {
        webTestClient
                .get()
                .uri("/swagger-ui/index.html")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .value(
                        "Content-Security-Policy",
                        policy -> assertThat(policy)
                                .contains("script-src 'self'", "connect-src 'self'", "frame-ancestors 'none'"));
    }

    // CSRF protection is switched off, which is only right while the API keeps nothing in the browser. See
    // ResourceServerConfiguration. If this fails, a cookie or a session has been added, and that decision
    // must be looked at again.
    @Test
    void noResponseSetsCookie() {
        List<WebTestClient.RequestHeadersSpec<?>> requests = List.of(
                webTestClient.get().uri("/v1/schemes").headers(setAuthorisation()),
                webTestClient.get().uri("/v1/schemes"),
                webTestClient.get().uri("/v1/schemes").header("Authorization", "Bearer not-a-token"),
                webTestClient.post().uri("/v1/schemes"),
                webTestClient.post().uri("/v1/schemes").headers(setAuthorisation()),
                webTestClient.delete().uri("/v1/schemes/example-growth-loan"),
                webTestClient.get().uri("/docs"),
                webTestClient.get().uri("/swagger-ui/index.html"),
                webTestClient.get().uri("/openapi.json"),
                webTestClient.get().uri("/health"));

        for (var request : requests) {
            request.exchange().expectHeader().doesNotExist("Set-Cookie");
        }
    }

    @Test
    void plainHttpRequestsAreAnsweredWhenHttpsOnlyIsOff() {
        webTestClient
                .get()
                .uri("/health")
                .header("X-Forwarded-Proto", "http")
                .exchange()
                .expectStatus()
                .isOk();
    }
}
