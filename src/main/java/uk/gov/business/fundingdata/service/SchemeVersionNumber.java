package uk.gov.business.fundingdata.service;

import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** A scheme's version, as it is sent in the {@code ETag} and {@code If-Match} headers: a number in quotes. */
public final class SchemeVersionNumber {

    // Nine digits, which always fit in an int.
    private static final Pattern QUOTED = Pattern.compile("\"(0|[1-9][0-9]{0,8})\"");

    private SchemeVersionNumber() {}

    public static String quoted(int version) {
        return "\"" + version + "\"";
    }

    /**
     * Reads the version from an {@code If-Match} header.
     *
     * @throws VersionNotGivenException if there is no header
     * @throws InvalidVersionException if it is anything but one version. A {@code *}, which would mean any version,
     *     is refused, because the person could then overwrite a change they had not seen
     */
    public static int from(@Nullable String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new VersionNotGivenException();
        }
        var version = QUOTED.matcher(ifMatch.strip());
        if (!version.matches()) {
            throw new InvalidVersionException();
        }
        return Integer.parseInt(version.group(1));
    }
}
