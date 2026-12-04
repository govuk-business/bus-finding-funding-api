package uk.gov.business.fundingdata.config

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class DatabaseUrlTest {
  @Test
  fun `a database address in Heroku's format is split into its parts`() {
    assertThat(databaseSettings("postgres://a-user:s3cret%2Fpass@db.example.com:5433/funding")).isEqualTo(
      mapOf(
        "DATABASE_HOST" to "db.example.com",
        "DATABASE_PORT" to "5433",
        "DATABASE_NAME" to "funding",
        "DATABASE_USERNAME" to "a-user",
        "DATABASE_PASSWORD" to "s3cret/pass",
      ),
    )
  }

  @Test
  fun `the usual port is used when none is given`() {
    assertThat(databaseSettings("postgresql://user:pass@db.example.com/funding")["DATABASE_PORT"]).isEqualTo("5432")
  }

  @Test
  fun `an address that is not a Postgres database is refused, without repeating the password`() {
    assertThatThrownBy { databaseSettings("mysql://user:s3cret@db.example.com/funding") }
      .hasMessage("DATABASE_URL must start with postgres://")
    assertThatThrownBy { databaseSettings("postgres://user:s3cret@db.example.com") }
      .hasMessage("DATABASE_URL has no database name")
  }
}
