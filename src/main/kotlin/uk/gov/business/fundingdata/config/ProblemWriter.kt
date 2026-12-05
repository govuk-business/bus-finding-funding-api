package uk.gov.business.fundingdata.config

import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import tools.jackson.databind.json.JsonMapper
import uk.gov.business.fundingdata.dto.Problem

/**
 * Writes a problem response from a filter or a security handler. These run before a request reaches an
 * endpoint, so `ApiExceptionHandler` does not see them. A refusal is never cached.
 */
internal fun HttpServletResponse.writeProblem(jsonMapper: JsonMapper, problem: Problem) {
  status = problem.status
  contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
  setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
  jsonMapper.writeValue(outputStream, problem)
}
