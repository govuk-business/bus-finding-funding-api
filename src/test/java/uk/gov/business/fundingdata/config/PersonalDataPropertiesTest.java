package uk.gov.business.fundingdata.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Period;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PersonalDataPropertiesTest {

    // With the settings in application.yml
    private final ApplicationContextRunner api = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Settings.class);

    @ParameterizedTest
    @CsvSource({"P18M, P18M", "1y, P1Y", "P1M, P1M", "P1Y6M, P1Y6M"})
    void timeCanBeSet(String setting, Period expected) {
        api.withPropertyValues("PERSONAL_DATA_KEPT_FOR=" + setting)
                .run(context -> assertThat(
                                context.getBean(PersonalDataProperties.class).keptFor())
                        .isEqualTo(expected));
    }

    @Test
    void timeIsTwoYearsUnlessSet() {
        api.run(context -> assertThat(
                        context.getBean(PersonalDataProperties.class).keptFor())
                .isEqualTo(Period.ofYears(2)));
    }

    // A number with no unit is read as days. It would remove almost everything, and it could not be put back.
    @ParameterizedTest
    @ValueSource(strings = {"2", "", "P30D", "P0Y", "-2y", "P1M-5D", "P2Y-23M", "two years"})
    void apiDoesNotStartIfTimeIsMissingOrTooShort(String setting) {
        api.withPropertyValues("PERSONAL_DATA_KEPT_FOR=" + setting)
                .run(context -> assertThat(context).hasFailed());
    }

    @EnableConfigurationProperties(PersonalDataProperties.class)
    static class Settings {}
}
