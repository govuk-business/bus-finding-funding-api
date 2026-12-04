package uk.gov.business.fundingdata.integration

import org.junit.jupiter.api.Test

class HealthAndInfoTest : IntegrationTestBase() {
  @Test
  fun `the health check needs no token, and reports that the API and its database are up`() {
    webTestClient.get().uri("/health").exchange()
      .expectStatus().isOk
      .expectBody().jsonPath("status").isEqualTo("UP")
  }

  @Test
  fun `the health check does not show details of the database`() {
    webTestClient.get().uri("/health").exchange()
      .expectBody().jsonPath("components").doesNotExist()
  }

  @Test
  fun `the liveness and readiness checks need no token`() {
    for (path in listOf("/health/liveness", "/health/readiness")) {
      webTestClient.get().uri(path).exchange()
        .expectStatus().isOk
        .expectBody().jsonPath("status").isEqualTo("UP")
    }
  }

  @Test
  fun `the info page needs no token, and shows what the API was built from`() {
    webTestClient.get().uri("/info").exchange()
      .expectStatus().isOk
      .expectBody()
      .jsonPath("app.name").isEqualTo("Funding data API")
      .jsonPath("app.build-number").isEqualTo("local")
      .jsonPath("app.git-ref").isEqualTo("local")
  }
}
