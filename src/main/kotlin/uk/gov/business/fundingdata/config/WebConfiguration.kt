package uk.gov.business.fundingdata.config

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Sends plain HTTP requests to HTTPS, when `HTTPS_REDIRECT` is `true`.
 *
 * Heroku ends HTTPS at its router and says how the request arrived in the `X-Forwarded-Proto` header.
 */
@Component
@ConditionalOnWebApplication
@Order(Ordered.HIGHEST_PRECEDENCE)
class HttpsRedirectFilter(
  @param:Value("\${funding-data.https-redirect}") private val enabled: Boolean,
) : OncePerRequestFilter() {
  override fun doFilterInternal(
    request: HttpServletRequest,
    response: HttpServletResponse,
    filterChain: FilterChain,
  ) {
    if (enabled && request.getHeader("X-Forwarded-Proto").equals("http", ignoreCase = true)) {
      val query = request.queryString?.let { "?$it" }.orEmpty()
      response.status = HttpStatus.MOVED_PERMANENTLY.value()
      response.setHeader(
        HttpHeaders.LOCATION,
        "https://${request.getHeader(HttpHeaders.HOST)}${request.requestURI}$query",
      )
      return
    }
    filterChain.doFilter(request, response)
  }
}

/**
 * Adds the headers every response has: the API is not listed in search results, and nothing can be loaded
 * by a page except on the documentation page.
 */
@Component
@ConditionalOnWebApplication
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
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
