package uk.gov.business.fundingdata.config

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import tools.jackson.databind.json.JsonMapper
import uk.gov.business.fundingdata.dto.Problem

/**
 * Adds the headers every response has: the API is not listed in search results, and nothing can be loaded
 * by a page except on the documentation page.
 */
@Component
@ConditionalOnWebApplication
@Order(Ordered.HIGHEST_PRECEDENCE)
class ResponseHeadersFilter : OncePerRequestFilter() {
  override fun doFilterInternal(
    request: HttpServletRequest,
    response: HttpServletResponse,
    filterChain: FilterChain,
  ) {
    response.setHeader("X-Robots-Tag", "noindex, nofollow")
    response.setHeader(
      "Content-Security-Policy",
      if (request.requestURI.startsWith("/swagger-ui/")) DOCS_POLICY else JSON_POLICY,
    )
    filterChain.doFilter(request, response)
  }

  private companion object {
    const val JSON_POLICY = "default-src 'none'; frame-ancestors 'none'"

    // Swagger UI is served by the API itself, and sets styles on elements as it draws the page.
    val DOCS_POLICY = listOf(
      "default-src 'none'",
      "script-src 'self'",
      "style-src 'self' 'unsafe-inline'",
      "img-src 'self' data:",
      "connect-src 'self'",
      "base-uri 'none'",
      "form-action 'none'",
      "frame-ancestors 'none'",
    ).joinToString("; ")
  }
}

/**
 * Refuses plain HTTP requests with status 403, when `HTTPS_ONLY` is `true`.
 *
 * Heroku ends HTTPS at its router and says how the request arrived in the `X-Forwarded-Proto` header. A
 * request without that header, such as a health check from a load balancer, is answered.
 *
 * The request is refused, not sent on to HTTPS. A client that sends its token over plain HTTP has already
 * exposed it, and a redirect would hide that mistake. A refusal also uses nothing from the request, so it
 * cannot be made to send anyone to another site.
 */
@Component
@ConditionalOnWebApplication
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class HttpsOnlyFilter(
  @param:Value("\${funding-data.https-only}") private val enabled: Boolean,
  private val jsonMapper: JsonMapper,
) : OncePerRequestFilter() {
  override fun doFilterInternal(
    request: HttpServletRequest,
    response: HttpServletResponse,
    filterChain: FilterChain,
  ) {
    if (enabled && request.getHeader("X-Forwarded-Proto").equals("http", ignoreCase = true)) {
      response.writeProblem(jsonMapper, Problem(HttpStatus.FORBIDDEN, HTTPS_REQUIRED_TITLE, HTTPS_REQUIRED_DETAIL))
      return
    }
    filterChain.doFilter(request, response)
  }

  companion object {
    const val HTTPS_REQUIRED_TITLE = "HTTPS required"
    const val HTTPS_REQUIRED_DETAIL =
      "Call this API with https://. If you sent a token with this request, ask for a new one, " +
        "because it may have been seen by others"
  }
}
