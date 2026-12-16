package uk.gov.business.fundingdata.resource;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.Problem;
import uk.gov.business.fundingdata.dto.SchemeOrigins;
import uk.gov.business.fundingdata.service.InvalidFilterException;
import uk.gov.business.fundingdata.service.OriginService;
import uk.gov.business.fundingdata.service.UnknownFilterException;

@RestController
@RequestMapping(path = "/v1/scheme-origins", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("hasRole('" + Roles.WRITE + "')")
@SecurityRequirement(name = OpenApiConfiguration.TOKEN_SECURITY_SCHEME)
@Tag(name = "Origins")
public class OriginResource {

    private static final List<String> FILTERS = List.of("id", "kind", "reference");
    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private static final String DESCRIPTION = """
            Returns what the API holds about each scheme but does not publish: its version, its origin, how it was found and who last checked it. Returns every scheme, or those matching all the filters. Use it to find the schemes that came from one workbook, or with `id` to show one scheme on a form. Requires role `FUNDING_DATA__RW`.

            Each filter can be given once, and must have a value.

            Schemes already held when origins were added have the origin `workbook`, `one-platform-workbook`.""";

    private final OriginService originService;

    public OriginResource(OriginService originService) {
        this.originService = originService;
    }

    @GetMapping
    @Operation(
            operationId = "listSchemeOrigins",
            summary = "List where schemes came from",
            description = DESCRIPTION,
            parameters = {
                @Parameter(
                        name = "id",
                        in = ParameterIn.QUERY,
                        description = "The scheme's identifier. If there is no such scheme, the list is empty.",
                        schema = @Schema(type = "string", minLength = 1, example = "start_up_loans_uk")),
                @Parameter(
                        name = "kind",
                        in = ParameterIn.QUERY,
                        description = "The kind of source.",
                        schema =
                                @Schema(
                                        type = "string",
                                        allowableValues = {"workbook", "validator", "entered-by-hand"})),
                @Parameter(
                        name = "reference",
                        in = ParameterIn.QUERY,
                        description = "The source's own reference, matched exactly.",
                        schema = @Schema(type = "string", minLength = 1, example = "one-platform-workbook"))
            },
            responses = {
                @ApiResponse(responseCode = "200", description = "The schemes and their origins, in order of ID."),
                @ApiResponse(
                        responseCode = "400",
                        description =
                                "A filter is not recognised, has no value, has a value that is not allowed, or is "
                                        + "given more than once.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "401",
                        description = "The token is missing, has expired or is not recognised. A token with the write "
                                + "role signed by a key that cannot carry it is also refused this way.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "403",
                        description = "The token does not have the role this needs. Requires role " + Roles.WRITE,
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<SchemeOrigins> listSchemeOrigins(HttpServletRequest request) {
        List<String> unknown = request.getParameterMap().keySet().stream()
                .filter(name -> !FILTERS.contains(name))
                .toList();
        if (!unknown.isEmpty()) {
            throw new UnknownFilterException(FILTERS, unknown);
        }

        // Not kept by the client, because it can name the person who checked a scheme.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(originService.getOrigins(
                        value(request, "id"), value(request, "kind"), value(request, "reference")));
    }

    // A filter that cannot be used is an error and not ignored, which would give back schemes that were not
    // asked for. The database cannot hold the null character, so nothing can match it.
    private static @Nullable String value(HttpServletRequest request, String filter) {
        String[] values = request.getParameterValues(filter);
        if (values == null) {
            return null;
        }
        if (values.length > 1) {
            throw new InvalidFilterException(filter + " can be given only once");
        }
        if (values[0].isBlank() || values[0].indexOf('\0') >= 0) {
            throw new InvalidFilterException(filter + " must have a value");
        }
        return values[0];
    }
}
