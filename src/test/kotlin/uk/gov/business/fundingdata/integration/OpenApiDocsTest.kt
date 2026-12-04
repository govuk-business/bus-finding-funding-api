package uk.gov.business.fundingdata.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

class OpenApiDocsTest : IntegrationTestBase() {
  @Autowired
  private lateinit var jsonMapper: JsonMapper

  private fun specification(): JsonNode = jsonMapper.readTree(
    webTestClient.get().uri("/openapi.json").accept(MediaType.APPLICATION_JSON).exchange()
      .expectStatus().isOk
      .expectBody(String::class.java).returnResult().responseBody,
  )

  // The specification of the TypeScript API this replaces.
  private fun currentSpecification(): JsonNode = jsonMapper.readTree(resource("/expected/current-openapi.json"))

  @Test
  fun `the specification is published without a token, in OpenAPI 3_1`() {
    assertThat(specification().get("openapi").asString()).startsWith("3.1")
  }

  // The HMPPS services check their specification with the swagger-parser library. It cannot be used here yet:
  // it needs an older version of the library that springdoc builds the specification with, and the two
  // cannot be loaded together. These checks cover the mistakes that are most likely.
  @Test
  fun `the specification is well formed`() {
    val spec = specification()

    assertThat(spec.at("/info/title").asString()).isNotBlank()
    assertThat(spec.at("/info/version").asString()).isNotBlank()

    // Every reference points to something in the document.
    assertThat(spec.references()).isNotEmpty.allSatisfy { reference ->
      assertThat(reference).startsWith("#/")
      assertThat(spec.at(reference.removePrefix("#")).isMissingNode).describedAs(reference).isFalse()
    }

    val operationIds = mutableListOf<String>()
    for ((path, operations) in spec.get("paths").properties()) {
      for ((method, operation) in operations.properties()) {
        operationIds.add(operation.get("operationId").asString())
        assertThat(operation.get("responses").propertyNames()).describedAs("$method $path responses").isNotEmpty

        // Every part of the path in braces is described as a required parameter.
        val declared = operation.get("parameters")?.toList().orEmpty()
          .filter { it.get("in").asString() == "path" && it.get("required").asBoolean() }
          .map { it.get("name").asString() }
        val inPath = Regex("\\{([^}]+)}").findAll(path).map { it.groupValues[1] }.toList()
        assertThat(declared).describedAs("$method $path path parameters").containsExactlyInAnyOrderElementsOf(inPath)
      }
    }
    assertThat(operationIds).doesNotHaveDuplicates()
  }

  private fun JsonNode.references(): List<String> = when {
    isObject -> properties().flatMap { (name, value) ->
      if (name ==
        "\$ref"
      ) {
        listOf(value.asString())
      } else {
        value.references()
      }
    }
    isArray -> toList().flatMap { it.references() }
    else -> emptyList()
  }

  @Test
  fun `the documentation page is published without a token`() {
    webTestClient.get().uri("/docs").exchange()
      .expectStatus().is3xxRedirection
      .expectHeader().value("Location") { assertThat(it).contains("/swagger-ui/index.html") }

    webTestClient.get().uri("/swagger-ui/index.html").exchange().expectStatus().isOk
  }

  @Test
  fun `the specification says the schemes need a token`() {
    val spec = specification()
    val scheme = spec.at("/components/securitySchemes/token")

    assertThat(scheme.get("type").asString()).isEqualTo("http")
    assertThat(scheme.get("scheme").asString()).isEqualTo("bearer")
    for (path in listOf("/v1/schemes", "/v1/schemes/{id}")) {
      val operation = spec.get("paths").get(path).get("get")
      assertThat(operation.get("security").toString()).isEqualTo("""[{"token":[]}]""")
      assertThat(operation.get("responses").propertyNames()).contains("401", "403")
    }
  }

  @Test
  fun `the specification has the same paths, filters and responses as the current API`() {
    val spec = specification()
    val current = currentSpecification()

    assertThat(
      spec.get("paths").propertyNames(),
    ).containsExactlyInAnyOrderElementsOf(current.get("paths").propertyNames())

    for (path in current.get("paths").propertyNames()) {
      val operation = spec.get("paths").get(path).get("get")
      val currentOperation = current.get("paths").get(path).get("get")

      assertThat(operation.get("operationId").asString()).isEqualTo(currentOperation.get("operationId").asString())
      assertThat(operation.get("parameters").toList().map { it.get("name").asString() to it.get("in").asString() })
        .containsExactlyInAnyOrderElementsOf(
          currentOperation.get("parameters").toList().map { it.get("name").asString() to it.get("in").asString() },
        )
      // Every response the current API documents is still documented. 403 is new: a token can lack the role.
      assertThat(
        operation.get("responses").propertyNames(),
      ).containsAll(currentOperation.get("responses").propertyNames())
    }
  }

  @Test
  fun `the published scheme format has the same properties as the current API`() {
    val schemas = specification().at("/components/schemas")
    val currentSchemas = currentSpecification().at("/components/schemas")

    for (name in listOf("Scheme", "SchemeList", "Problem")) {
      assertThat(schemas.get(name).get("properties").propertyNames())
        .describedAs("$name properties")
        .containsExactlyInAnyOrderElementsOf(currentSchemas.get(name).get("properties").propertyNames())
      assertThat(schemas.get(name).get("required").toList().map { it.asString() })
        .describedAs("$name required properties")
        .containsExactlyInAnyOrderElementsOf(currentSchemas.get(name).get("required").toList().map { it.asString() })
    }

    assertThat(schemas.at("/Scheme/properties/areas").toString() + schemas.get("Areas"))
      .contains("countries", "regions", "localAuthorities")
    assertThat(schemas.get("Amount").get("properties").propertyNames()).containsExactlyInAnyOrder("min", "max")
  }
}
