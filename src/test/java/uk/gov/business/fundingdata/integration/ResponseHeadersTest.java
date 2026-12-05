package uk.gov.business.fundingdata.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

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
