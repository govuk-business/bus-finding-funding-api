package uk.gov.business.fundingdata.config

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class DatabaseUrlTest {
  @Test
  fun `a database address in Heroku's format is split into its parts`() {
    assertThat(DatabaseUrl.settings("postgres://a-user:s3cret%2Fpass@db.example.com:5433/funding")).isEqualTo(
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
    assertThat(DatabaseUrl.settings("postgresql://user:pass@db.example.com/funding")["DATABASE_PORT"]).isEqualTo("5432")
  }

  @Test
  fun `a plus sign in a password is kept, not read as a space`() {
    val settings = DatabaseUrl.settings("postgres://a+user:pa+ss%2Bw%20rd@db.example.com/funding")

    assertThat(settings["DATABASE_USERNAME"]).isEqualTo("a+user")
    assertThat(settings["DATABASE_PASSWORD"]).isEqualTo("pa+ss+w rd")
  }

  @Test
  fun `an address that cannot be read is refused, without repeating the password`() {
    for (address in listOf(
      "postgres://user:s3cret pass@db.example.com/funding",
      "postgres://user:s3cret%zz@db.example.com/funding",
      "postgres://user:s3cret%@db.example.com/funding",
      "postgres://user:s3cret[@db.example.com/funding",
    )) {
      assertThatThrownBy { DatabaseUrl.settings(address) }
        .isInstanceOf(IllegalArgumentException::class.java)
        .hasMessage("DATABASE_URL is not a valid address")
        .hasNoCause()
    }
  }

  @Test
  fun `an address that is not a Postgres database is refused, without repeating the password`() {
    assertThatThrownBy { DatabaseUrl.settings("mysql://user:s3cret@db.example.com/funding") }
      .hasMessage("DATABASE_URL must start with postgres://")
    assertThatThrownBy { DatabaseUrl.settings("postgres://user:s3cret@db.example.com") }
      .hasMessage("DATABASE_URL has no database name")
  }
}
