package uk.gov.business.fundingdata.config

import org.springframework.test.context.DynamicPropertyRegistry
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/**
 * A real Postgres database for the tests, started once in Docker and shared by every test class. It is the
 * same major version as the database the API runs on.
 */
object PostgresTestContainer {
  private val instance: PostgreSQLContainer by lazy {
    PostgreSQLContainer(DockerImageName.parse("postgres").withTag("18")).apply {
      withDatabaseName("funding_test")
      withUsername("funding")
      withPassword("funding")
      setWaitStrategy(Wait.forListeningPort())
      start()
    }
  }

  fun setupProperties(registry: DynamicPropertyRegistry) {
    registry.add("spring.datasource.url", instance::getJdbcUrl)
    registry.add("spring.datasource.username", instance::getUsername)
    registry.add("spring.datasource.password", instance::getPassword)
  }
}
