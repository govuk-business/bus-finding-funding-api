package uk.gov.business.fundingdata.resource

import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.AccessDeniedException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import uk.gov.business.fundingdata.dto.Problem
import uk.gov.business.fundingdata.service.InvalidTypeException
import uk.gov.business.fundingdata.service.SchemeNotFoundException
import uk.gov.business.fundingdata.service.UnknownFilterException

/**
 * Turns errors into responses in the RFC 9457 problem format.
 *
 * Spring raises some errors itself before a request reaches an endpoint: a path or a method the API does
 * not have, a response format it cannot send, a request body it cannot read. `ResponseEntityExceptionHandler`
 * gives each its proper status, and this class puts them into our format. Without it they would all be
 * reported as status 500, as if the API had failed.
 */
@RestControllerAdvice
class ApiExceptionHandler : ResponseEntityExceptionHandler() {
  @ExceptionHandler(UnknownFilterException::class)
  fun handleUnknownFilter(e: UnknownFilterException) = problem(HttpStatus.BAD_REQUEST, "Unknown filter", e.message)

  @ExceptionHandler(InvalidTypeException::class)
  fun handleInvalidType(e: InvalidTypeException) = problem(HttpStatus.BAD_REQUEST, "Invalid type", e.message)

  @ExceptionHandler(SchemeNotFoundException::class)
  fun handleSchemeNotFound(e: SchemeNotFoundException) = problem(HttpStatus.NOT_FOUND, "Scheme not found", e.message)

  // The token is valid, but does not have the role the endpoint needs.
  @ExceptionHandler(AccessDeniedException::class)
  fun handleAccessDenied(e: AccessDeniedException) = problem(HttpStatus.FORBIDDEN, FORBIDDEN_TITLE, FORBIDDEN_DETAIL)

  @ExceptionHandler(Exception::class)
  fun handleUnexpected(e: Exception): ResponseEntity<Problem> {
    log.error("Unexpected error", e)
    return problem(HttpStatus.INTERNAL_SERVER_ERROR, UNEXPECTED_TITLE)
  }

  // An error Spring raised itself. Only a failure of the API is logged as an error.
  override fun handleExceptionInternal(
    ex: Exception,
    body: Any?,
    headers: HttpHeaders,
    statusCode: HttpStatusCode,
    request: WebRequest,
  ): ResponseEntity<Any>? {
    if (statusCode.is5xxServerError) log.error("Unexpected error", ex)
    return super.handleExceptionInternal(ex, body, headers, statusCode, request)
  }

  // Replaces Spring's own problem response with ours. The headers are kept: they say which methods or
  // formats the API does have.
  override fun createResponseEntity(
    body: Any?,
    headers: HttpHeaders,
    statusCode: HttpStatusCode,
    request: WebRequest,
  ): ResponseEntity<Any> {
    val status = HttpStatus.valueOf(statusCode.value())
    return ResponseEntity.status(status)
      .headers(headers)
      .contentType(MediaType.APPLICATION_PROBLEM_JSON)
      .body(Problem(status, title(status)))
  }

  // The status's own name, as a sentence: "Not found", "Method not allowed", "Not acceptable".
  private fun title(status: HttpStatus) = if (status.is5xxServerError) {
    UNEXPECTED_TITLE
  } else {
    status.reasonPhrase.lowercase().replaceFirstChar { it.uppercase() }
  }

  private fun problem(
    status: HttpStatus,
    title: String,
    detail: String? = null,
  ): ResponseEntity<Problem> =
    ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(Problem(status, title, detail))

  companion object {
    private val log = LoggerFactory.getLogger(ApiExceptionHandler::class.java)
    const val FORBIDDEN_TITLE = "Not allowed"
    const val FORBIDDEN_DETAIL = "The token does not have the role this needs"
    const val UNEXPECTED_TITLE = "Sorry, there is a problem with the API"
  }
}
