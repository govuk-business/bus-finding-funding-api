package uk.gov.business.fundingdata.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import uk.gov.business.fundingdata.constants.FundingType;
import uk.gov.business.fundingdata.integration.IntegrationTestBase;

@DisplayName("The fixed lists in the code match the tables the migrations fill")
class ConstantsTableTest extends IntegrationTestBase {

    @Test
    void fundingTypes() {
        record Type(String code, String name) {}

        var inDatabase = jdbcClient
                .sql("select code, name from funding_types order by code")
                .query((rs, _) -> new Type(rs.getString("code"), rs.getString("name")))
                .list();
        var inCode = Stream.of(FundingType.values())
                .map(type -> new Type(type.getCode(), type.getDescription()))
                .sorted(Comparator.comparing(Type::code))
                .toList();

        assertThat(inDatabase).isEqualTo(inCode);
    }
}
