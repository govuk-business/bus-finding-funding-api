package uk.gov.business.fundingdata.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class WhoMadeChangesTest {

    private static final String PERSON = "sam.jones@dsit.gov.uk";

    @Test
    void whenOffThePersonIsNotReadAndTheStartUpLogSaysSo(CapturedOutput output) {
        var whoMadeChanges = new WhoMadeChanges(false);

        assertThat(whoMadeChanges.recorded()).isFalse();
        assertThat(whoMadeChanges.changedBy("admin", "token-1", PERSON))
                .isEqualTo(new ChangedBy("admin", "token-1", null));
        assertThat(whoMadeChanges.changedBy("admin", "token-1", "not an address"))
                .isEqualTo(new ChangedBy("admin", "token-1", null));
        assertThat(output.getAll())
                .contains("Not recording who made each change to a scheme (RECORD_WHO_MADE_CHANGES is off)");
    }

    @Test
    void whenOnThePersonIsNeededAndTheStartUpLogSaysSo(CapturedOutput output) {
        var whoMadeChanges = new WhoMadeChanges(true);

        assertThat(whoMadeChanges.recorded()).isTrue();
        assertThat(whoMadeChanges.changedBy("admin", "token-1", PERSON))
                .isEqualTo(new ChangedBy("admin", "token-1", PERSON));
        assertThatThrownBy(() -> whoMadeChanges.changedBy("admin", "token-1", null))
                .isInstanceOf(PersonNotGivenException.class);
        assertThat(output.getAll())
                .contains("Recording who made each change to a scheme (RECORD_WHO_MADE_CHANGES is on)");
    }
}
