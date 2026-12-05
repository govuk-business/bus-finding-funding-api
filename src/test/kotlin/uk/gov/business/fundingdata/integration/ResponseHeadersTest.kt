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
  fun `plain HTTP requests are answered when HTTPS only is off`() {
    webTestClient.get().uri("/health").header("X-Forwarded-Proto", "http").exchange().expectStatus().isOk
  }
}

@TestPropertySource(properties = ["funding-data.https-only=true"])
class HttpsOnlyTest : IntegrationTestBase() {
  @Test
  fun `a plain HTTP request is refused, not redirected, even with a valid token`() {
    webTestClient.get().uri("/v1/schemes?type=loan").header("X-Forwarded-Proto", "http")
      .headers(setAuthorisation()).exchange()
      .expectStatus().isForbidden
      .expectHeader().contentType("application/problem+json")
      .expectHeader().valueEquals("Cache-Control", "no-store")
      .expectHeader().valueEquals("X-Robots-Tag", "noindex, nofollow")
      .expectHeader().valueEquals("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")
      .expectHeader().doesNotExist("Location")
      .expectBody()
      .jsonPath("$.title").isEqualTo("HTTPS required")
      .jsonPath("$.status").isEqualTo(403)
      .jsonPath("$.detail").value<String> { assertThat(it).startsWith("Call this API with https://") }
  }

  @Test
  fun `the response uses nothing from the request`() {
    webTestClient.get().uri("/v1/schemes?next=https://example.com").header("X-Forwarded-Proto", "http")
      .header("X-Forwarded-Host", "example.com").exchange()
      .expectStatus().isForbidden
      .expectHeader().doesNotExist("Location")
      .expectBody(String::class.java).value { assertThat(it).doesNotContain("example.com") }
  }

  @Test
  fun `the open paths are refused over plain HTTP too`() {
    webTestClient.get().uri("/health").header("X-Forwarded-Proto", "HTTP").exchange().expectStatus().isForbidden
  }

  @Test
  fun `HTTPS requests are answered`() {
    webTestClient.get().uri("/health").header("X-Forwarded-Proto", "https").exchange().expectStatus().isOk
  }

  @Test
  fun `a request that does not say how it arrived is answered, so a load balancer can check the health`() {
    webTestClient.get().uri("/health").exchange().expectStatus().isOk
  }
}
