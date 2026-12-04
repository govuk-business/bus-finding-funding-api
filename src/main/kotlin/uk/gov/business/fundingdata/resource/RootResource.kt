package uk.gov.business.fundingdata.resource

import io.swagger.v3.oas.annotations.Hidden
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * The open pages that are not part of the API: the root, which goes to the documentation, and `robots.txt`.
 */
@RestController
@Hidden
class RootResource {
  @GetMapping("/")
  fun root(): ResponseEntity<Unit> =
    ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, "/docs").build()

  // Asks search engines not to crawl the API.
  @GetMapping("/robots.txt", produces = [MediaType.TEXT_PLAIN_VALUE])
  fun robots(): String = "User-agent: *\nDisallow: /\n"
}
