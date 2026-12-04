package uk.gov.business.fundingdata.jpa

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import uk.gov.business.fundingdata.constants.FundingType
import uk.gov.business.fundingdata.integration.IntegrationTestBase

@DisplayName("The fixed lists in the code match the tables the migrations fill")
class ConstantsTableTest : IntegrationTestBase() {
  @Test
  fun `funding types`() {
    val inDatabase = jdbcClient.sql("select code, name from funding_types order by code")
      .query { rs, _ -> rs.getString("code") to rs.getString("name") }
      .list()

    assertThat(inDatabase).isEqualTo(FundingType.entries.map { it.code to it.description }.sortedBy { it.first })
  }
}
