package uk.gov.business.fundingdata.constants;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** The kinds of source a scheme can come from. The {@code schemes} table allows the same ones. */
public enum OriginKind {
    WORKBOOK("workbook"),
    VALIDATOR("validator"),
    ENTERED_BY_HAND("entered-by-hand");

    private static final List<String> CODES =
            Stream.of(values()).map(OriginKind::getCode).toList();

    private final String code;

    OriginKind(String code) {
        this.code = code;
    }

    /** The value used in the database and by the API. */
    public String getCode() {
        return code;
    }

    /** Whether a source of this kind has a reference of its own. A scheme that was typed in has none. */
    public boolean hasReference() {
        return this != ENTERED_BY_HAND;
    }

    /** The code of every kind, in the order they are listed here. */
    public static List<String> codes() {
        return CODES;
    }

    public static Optional<OriginKind> of(String code) {
        return Stream.of(values()).filter(kind -> kind.code.equals(code)).findFirst();
    }
}
