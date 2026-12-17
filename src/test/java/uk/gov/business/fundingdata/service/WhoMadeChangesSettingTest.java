package uk.gov.business.fundingdata.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** RECORD_WHO_MADE_CHANGES, read through application.yml as the API reads it. */
class WhoMadeChangesSettingTest {

    private final ApplicationContextRunner api = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(WhoMadeChanges.class);

    @Test
    void offUnlessSet() {
        api.run(context ->
                assertThat(context.getBean(WhoMadeChanges.class).recorded()).isFalse());
    }

    @ParameterizedTest
    @CsvSource({"true, true", "TRUE, true", "false, false"})
    void canBeSet(String setting, boolean expected) {
        api.withPropertyValues("RECORD_WHO_MADE_CHANGES=" + setting)
                .run(context -> assertThat(context.getBean(WhoMadeChanges.class).recorded())
                        .isEqualTo(expected));
    }

    // A mistake stops the API starting, rather than leaving it on or off without anyone knowing.
    @ParameterizedTest
    @ValueSource(strings = {"ture", "maybe", "2"})
    void apiDoesNotStartWithAValueThatIsNotTrueOrFalse(String setting) {
        api.withPropertyValues("RECORD_WHO_MADE_CHANGES=" + setting)
                .run(context -> assertThat(context).hasFailed());
    }
}
