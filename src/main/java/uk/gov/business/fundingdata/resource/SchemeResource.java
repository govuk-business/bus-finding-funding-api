package uk.gov.business.fundingdata.resource;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.Problem;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeList;
import uk.gov.business.fundingdata.service.SchemeService;
import uk.gov.business.fundingdata.service.UnknownFilterException;

@RestController
@RequestMapping(path = "/v1/schemes", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("hasRole('" + Roles.READ + "')")
@SecurityRequirement(name = OpenApiConfiguration.TOKEN_SECURITY_SCHEME)
@Tag(name = "Schemes")
public class SchemeResource {

    /** The filters a list of schemes takes. Only these are written to the request log. */
    public static final List<String> FILTERS = List.of("type", "sector", "purpose");

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final SchemeService schemeService;

    public SchemeResource(SchemeService schemeService) {
        this.schemeService = schemeService;
    }

    @GetMapping
    @Operation(
            operationId = "listSchemes",
            summary = "List funding schemes",
            description = "Returns every scheme, or only those matching the filters. Repeat a filter to match any of "
                    + "its values, for example `?type=loan&type=grant`. Requires role " + Roles.READ,
            parameters = {
                @Parameter(
                        name = "type",
                        in = ParameterIn.QUERY,
                        description = "The type of funding.",
                        array =
                                @ArraySchema(
                                        schema =
                                                @Schema(
                                                        type = "string",
                                                        allowableValues = {"loan", "grant", "equity"}))),
                @Parameter(
                        name = "sector",
                        in = ParameterIn.QUERY,
                        description = "A sector the business is in. Schemes open to every sector are included.",
                        array = @ArraySchema(schema = @Schema(type = "string", example = "manufacturing"))),
                @Parameter(
                        name = "purpose",
                        in = ParameterIn.QUERY,
                        description =
                                "Something the business wants the funding for. Schemes for any purpose are included.",
                        array = @ArraySchema(schema = @Schema(type = "string", example = "equipment")))
            },
            responses = {
                @ApiResponse(responseCode = "200", description = "The schemes."),
                @ApiResponse(
                        responseCode = "400",
                        description = "A filter is not recognised or has a value that is not allowed.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "401",
                        description = "The token is missing, has expired or is not recognised.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "403",
                        description = "The token does not have the role this needs. Requires role " + Roles.READ,
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<SchemeList> listSchemes(HttpServletRequest request) {
        // Filters that are not recognised are errors, not ignored.
        List<String> unknown = request.getParameterMap().keySet().stream()
                .filter(name -> !FILTERS.contains(name))
                .toList();
        if (!unknown.isEmpty()) {
            throw new UnknownFilterException(FILTERS, unknown);
        }

        return cached(schemeService.getSchemes(
                values(request, "type"), values(request, "sector"), values(request, "purpose")));
    }

    @GetMapping("/{id}")
    @Operation(
            operationId = "getScheme",
            summary = "Get one funding scheme",
            description = "Requires role " + Roles.READ,
            responses = {
                @ApiResponse(responseCode = "200", description = "The scheme."),
                @ApiResponse(
                        responseCode = "401",
                        description = "The token is missing, has expired or is not recognised.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "403",
                        description = "The token does not have the role this needs. Requires role " + Roles.READ,
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "404",
                        description = "There is no scheme with this identifier.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<Scheme> getScheme(
            @Parameter(description = "The scheme's identifier. It does not change.", example = "start_up_loans_uk")
                    @PathVariable
                    String id) {
        return cached(schemeService.getScheme(id));
    }

    // Only the client that asked can keep a response. A shared cache must not give it to another caller.
    private static <T> ResponseEntity<T> cached(T body) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300")
                .body(body);
    }

    // A filter's values, whether it was given once or repeated. A value is not split at commas.
    private static List<String> values(HttpServletRequest request, String filter) {
        String[] values = request.getParameterValues(filter);
        return values == null
                ? List.of()
                : Stream.of(values).filter(value -> !value.isEmpty()).toList();
    }
}
