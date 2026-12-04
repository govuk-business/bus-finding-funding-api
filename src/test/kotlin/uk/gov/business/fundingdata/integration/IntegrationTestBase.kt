package uk.gov.business.fundingdata.integration

import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.core.io.ClassPathResource
import org.springframework.http.HttpHeaders
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import uk.gov.business.fundingdata.config.PostgresTestContainer
import uk.gov.business.fundingdata.constants.Roles
import uk.gov.business.fundingdata.helper.JwtAuthorisationHelper
import javax.sql.DataSource

/**
 * Starts the whole API on a free port, with a real database holding the made-up example schemes, so tests
 * call it over HTTP as a client would.
 */
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureWebTestClient
@ActiveProfiles("test")
abstract class IntegrationTestBase {
  @Autowired
  protected lateinit var webTestClient: WebTestClient

  @Autowired
  protected lateinit var jdbcClient: JdbcClient

  @Autowired
  private lateinit var dataSource: DataSource

  @BeforeEach
  fun loadExampleSchemes() {
    jdbcClient.sql("delete from schemes").update()
    ResourceDatabasePopulator(ClassPathResource("db/example-schemes.sql")).execute(dataSource)
  }

  /** Sends a token with the role that allows reading, unless other roles are given. */
  protected fun setAuthorisation(roles: List<String> = listOf(Roles.READ)): (HttpHeaders) -> Unit =
    JwtAuthorisationHelper.setAuthorisation(roles = roles)

  protected fun resource(name: String): String = this::class.java.getResource(name)?.readText()
    ?: throw IllegalArgumentException("There is no test resource $name")

  companion object {
    @Suppress("unused")
    @JvmStatic
    @DynamicPropertySource
    fun properties(registry: DynamicPropertyRegistry) {
      PostgresTestContainer.setupProperties(registry)
      registry.add("funding-data.token.public-key") { JwtAuthorisationHelper.publicKeyPem }
    }
  }
}
