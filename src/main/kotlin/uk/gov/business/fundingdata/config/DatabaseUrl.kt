package uk.gov.business.fundingdata.config

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Turns a database address in the form Heroku provides, `postgres://user:password@host:port/name`,
 * into the separate settings that `application.yml` reads.
 */
fun databaseSettings(databaseUrl: String): Map<String, String> {
  val uri = URI(databaseUrl)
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

private fun decode(value: String) = URLDecoder.decode(value, StandardCharsets.UTF_8)
