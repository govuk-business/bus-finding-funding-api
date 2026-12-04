package uk.gov.business.fundingdata.resource

import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.AccessDeniedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.NoHandlerFoundException
import org.springframework.web.servlet.resource.NoResourceFoundException
import uk.gov.business.fundingdata.dto.Problem
import uk.gov.business.fundingdata.service.InvalidTypeException
import uk.gov.business.fundingdata.service.SchemeNotFoundException
import uk.gov.business.fundingdata.service.UnknownFilterException

/**
 * Turns errors into responses in the RFC 9457 problem format.
 */
@RestControllerAdvice
class ApiExceptionHandler {
  @ExceptionHandler(UnknownFilterException::class)
  fun handleUnknownFilter(e: UnknownFilterException) = problem(HttpStatus.BAD_REQUEST, "Unknown filter", e.message)

  @ExceptionHandler(InvalidTypeException::class)
  fun handleInvalidType(e: InvalidTypeException) = problem(HttpStatus.BAD_REQUEST, "Invalid type", e.message)

  @ExceptionHandler(SchemeNotFoundException::class)
  fun handleSchemeNotFound(e: SchemeNotFoundException) = problem(HttpStatus.NOT_FOUND, "Scheme not found", e.message)

  @ExceptionHandler(NoResourceFoundException::class, NoHandlerFoundException::class)
  fun handleNotFound(e: Exception) = problem(HttpStatus.NOT_FOUND, "Not found")

  @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
  fun handleMethodNotAllowed(e: HttpRequestMethodNotSupportedException): ResponseEntity<Problem> =
    ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
      .contentType(MediaType.APPLICATION_PROBLEM_JSON)
      .header(HttpHeaders.ALLOW, e.supportedMethods.orEmpty().joinToString(", "))
      .body(Problem(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"))

  // The token is valid, but does not have the role the endpoint needs.
  @ExceptionHandler(AccessDeniedException::class)
  fun handleAccessDenied(e: AccessDeniedException) = problem(HttpStatus.FORBIDDEN, FORBIDDEN_TITLE, FORBIDDEN_DETAIL)

  @ExceptionHandler(Exception::class)
  fun handleException(e: Exception): ResponseEntity<Problem> {
    log.error("Unexpected error", e)
    return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Sorry, there is a problem with the API")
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
  }
}
