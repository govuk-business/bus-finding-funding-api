package uk.gov.business.fundingdata

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import uk.gov.business.fundingdata.config.databaseSettings

@SpringBootApplication
@ConfigurationPropertiesScan
class FundingDataApi

fun main(args: Array<String>) {
  // Heroku gives the database as one address, DATABASE_URL. Spring needs its parts.
  System.getenv("DATABASE_URL")?.let { url ->
    databaseSettings(url).forEach { (name, value) -> System.setProperty(name, value) }
  }

  runApplication<FundingDataApi>(*args)
}
