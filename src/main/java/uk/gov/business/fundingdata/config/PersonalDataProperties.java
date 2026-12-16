package uk.gov.business.fundingdata.config;

import static java.util.Objects.requireNonNull;

import java.time.Period;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How long personal data is kept in the history of a scheme. What is removed cannot be put back, so the API does not
 * start if the time is missing or is shorter than a month. A number with no unit would be read as days.
 *
 * @param keptFor how long after a change it is kept, for example {@code P2Y} for two years
 */
@ConfigurationProperties("funding-data.personal-data")
public record PersonalDataProperties(@Nullable Period keptFor) {

    public PersonalDataProperties {
        if (keptFor == null || keptFor.isNegative() || keptFor.toTotalMonths() < 1) {
            throw new IllegalArgumentException(
                    "PERSONAL_DATA_KEPT_FOR must be a month or more, for example P2Y for two years or P18M for 18 months");
        }
    }

    // Spring can give no value, and the API does not start without one.
    @Override
    public Period keptFor() {
        return requireNonNull(keptFor);
    }
}
