package uk.gov.business.fundingdata.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment.NONE
import org.springframework.context.ApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.web.SecurityFilterChain
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import uk.gov.business.fundingdata.config.PostgresTestContainer

/**
 * The release step brings the database up to date and serves nothing, so it must start without the
 * public key that tokens are checked with.
 */
@SpringBootTest(webEnvironment = NONE)
@ActiveProfiles("test", "release")
class ReleaseStepTest {
  @Autowired
  private lateinit var context: ApplicationContext

  @Autowired
  private lateinit var jdbcClient: JdbcClient

  @Test
  fun `the release step starts without a token public key and runs the migrations`() {
    assertThat(context.getBeansOfType(SecurityFilterChain::class.java)).isEmpty()

    val migrations = jdbcClient.sql("select count(*) from flyway_schema_history where success")
      .query(Int::class.java).single()
    assertThat(migrations).isPositive()
  }

  companion object {
    @Suppress("unused")
    @JvmStatic
    @DynamicPropertySource
    fun properties(registry: DynamicPropertyRegistry) = PostgresTestContainer.setupProperties(registry)
  }
}
