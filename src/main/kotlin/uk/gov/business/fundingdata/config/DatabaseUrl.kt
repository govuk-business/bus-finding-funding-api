package uk.gov.business.fundingdata.config

import org.springframework.web.util.UriUtils
import java.net.URI
import java.net.URISyntaxException
import java.nio.charset.StandardCharsets

/**
 * Turns a database address in the form Heroku provides, `postgres://user:password@host:port/name`,
 * into the separate settings that `application.yml` reads.
 *
 * No error from here repeats the address, because it holds the password and errors go to the logs.
 */
fun databaseSettings(databaseUrl: String): Map<String, String> {
  val uri = try {
    URI(databaseUrl)
  } catch (_: URISyntaxException) {
    // Java's own error repeats the whole address, so it is not passed on.
    throw IllegalArgumentException("DATABASE_URL is not a valid address")
  }
  require(uri.scheme in listOf("postgres", "postgresql")) { "DATABASE_URL must start with postgres://" }
  val host = requireNotNull(uri.host) { "DATABASE_URL has no host" }
  val name = uri.path.orEmpty().removePrefix("/")
  require(name.isNotEmpty()) { "DATABASE_URL has no database name" }

  val (username, password) = uri.rawUserInfo.orEmpty().split(":", limit = 2).map(::decode).let {
    it.getOrElse(0) { "" } to it.getOrElse(1) { "" }
  }

  return mapOf(
    "DATABASE_HOST" to host,
    "DATABASE_PORT" to (if (uri.port == -1) 5432 else uri.port).toString(),
    "DATABASE_NAME" to name,
    "DATABASE_USERNAME" to username,
    "DATABASE_PASSWORD" to password,
  )
}

// Decodes as an address is decoded, which leaves a plus sign alone. Java's URLDecoder is for form values,
// and would turn a plus sign in a password into a space.
private fun decode(value: String) = UriUtils.decode(value, StandardCharsets.UTF_8)
