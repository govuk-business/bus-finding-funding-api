package uk.gov.business.fundingdata.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.servlet.mvc.method.RequestMappingInfo
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * Fails if any endpoint has no access rule, so a new endpoint cannot be left open by mistake. An endpoint that
 * is meant to be open has to be named here.
 *
 * Adapted from ResourceSecurityTest in https://github.com/ministryofjustice/hmpps-incident-reporting-api
 * (MIT licence, Copyright (c) Crown Copyright (Ministry of Justice)).
 */
class ResourceSecurityTest : IntegrationTestBase() {
  @Autowired
  private lateinit var context: ApplicationContext

  // Open to anyone. Each is also in ResourceServerConfiguration.OPEN_PATHS.
  private val openEndpoints = setOf(
    "GET /",
    "GET /robots.txt",
    "GET /openapi.json",
    "GET /openapi.json/swagger-config",
    "GET /docs",
  )

  // Need a token, but no role. They come with Spring Boot and springdoc, and show nothing that a role
  // protects: the error page, and the specification again as YAML.
  private val tokenOnlyEndpoints = setOf(
    "* /error",
    "GET /openapi.json.yaml",
  )

  @Test
  fun `every endpoint is protected with PreAuthorize, apart from the named open ones`() {
    val found = mutableSetOf<String>()

    context.getBeansOfType(RequestMappingHandlerMapping::class.java).forEach { (_, mapping) ->
      mapping.handlerMethods.forEach { (mappingInfo, method) ->
        val classAnnotation = method.beanType.getAnnotation(PreAuthorize::class.java)
        val annotation = method.getMethodAnnotation(PreAuthorize::class.java)
        mappingInfo.mappings().forEach {
          found.add(it)
          if (classAnnotation == null && annotation == null) {
            assertThat(openEndpoints + tokenOnlyEndpoints).withFailMessage {
              "Found $it ($method) with no PreAuthorize annotation"
            }.contains(it)
          }
        }
      }
    }

    // Guards against the test passing because it found nothing to check.
    assertThat(found).contains("GET /v1/schemes", "GET /v1/schemes/{id}")
    // A name left here after its endpoint has gone could excuse a new one by mistake.
    assertThat(found).containsAll(openEndpoints + tokenOnlyEndpoints)
  }

  @Test
  fun `the endpoints with no role still need a token`() {
    for (endpoint in tokenOnlyEndpoints) {
      webTestClient.get().uri(endpoint.substringAfter(" ")).exchange().expectStatus().isUnauthorized
    }
  }

  @Test
  fun `the open endpoints need no token`() {
    for (endpoint in openEndpoints) {
      webTestClient.get().uri(endpoint.substringAfter(" ")).exchange().expectStatus().value {
        assertThat(it).isLessThan(400)
      }
    }
  }
}

// An endpoint mapped without naming a method answers every method, and is shown here as "*".
private fun RequestMappingInfo.mappings() = methodsCondition.methods.map { it.name }.ifEmpty { listOf("*") }
  .flatMap { method -> pathPatternsCondition?.patternValues.orEmpty().map { "$method $it" } }
