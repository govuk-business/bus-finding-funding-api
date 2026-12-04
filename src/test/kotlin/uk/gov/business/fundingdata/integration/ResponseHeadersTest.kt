package uk.gov.business.fundingdata.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.context.TestPropertySource

class ResponseHeadersTest : IntegrationTestBase() {
  @Test
  fun `search engines are asked not to list the API`() {
    webTestClient.get().uri("/robots.txt").exchange()
      .expectStatus().isOk
      .expectHeader().valueEquals("X-Robots-Tag", "noindex, nofollow")
      .expectBody(String::class.java).isEqualTo("User-agent: *\nDisallow: /\n")
  }

  @Test
  fun `the root goes to the documentation`() {
    webTestClient.get().uri("/").exchange()
      .expectStatus().isFound
      .expectHeader().valueEquals("Location", "/docs")
  }

  @Test
  fun `a scheme response can be cached only by the client that asked, and cannot be read by a website`() {
    webTestClient.get().uri("/v1/schemes").headers(setAuthorisation()).exchange()
      .expectStatus().isOk
      .expectHeader().valueEquals("Cache-Control", "private, max-age=300")
      .expectHeader().valueEquals("X-Robots-Tag", "noindex, nofollow")
      .expectHeader().valueEquals("X-Content-Type-Options", "nosniff")
      .expectHeader().valueEquals("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
      .expectHeader().doesNotExist("Access-Control-Allow-Origin")
  }

  @Test
  fun `the documentation page can load its own scripts and styles, and nothing else`() {
    webTestClient.get().uri("/swagger-ui/index.html").exchange()
      .expectStatus().isOk
      .expectHeader().value("Content-Security-Policy") {
        assertThat(it).contains("script-src 'self'", "connect-src 'self'", "frame-ancestors 'none'")
      }
  }

  @Test
  fun `plain HTTP requests are answered when the HTTPS redirect is off`() {
    webTestClient.get().uri("/health").header("X-Forwarded-Proto", "http").exchange().expectStatus().isOk
  }
}

@TestPropertySource(properties = ["funding-data.https-redirect=true"])
class HttpsRedirectTest : IntegrationTestBase() {
  @Test
  fun `plain HTTP requests are redirected to HTTPS`() {
    webTestClient.get().uri("/v1/schemes?type=loan").header("X-Forwarded-Proto", "http").exchange()
      .expectStatus().isEqualTo(301)
      .expectHeader().value("Location") { assertThat(it).matches("https://localhost:\\d+/v1/schemes\\?type=loan") }
  }

  @Test
  fun `HTTPS requests are answered`() {
    webTestClient.get().uri("/health").header("X-Forwarded-Proto", "https").exchange().expectStatus().isOk
  }
}
