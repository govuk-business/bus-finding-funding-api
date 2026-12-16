package uk.gov.business.fundingdata.resource;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.NewScheme;
import uk.gov.business.fundingdata.dto.Problem;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeHistory;
import uk.gov.business.fundingdata.dto.SchemeList;
import uk.gov.business.fundingdata.dto.ValidationProblem;
import uk.gov.business.fundingdata.service.ChangedBy;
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

    private static final String ADD_DESCRIPTION = """
            Adds a new scheme. Send the whole scheme in the format the API publishes, with its `origin`.

            Every rule is checked before anything is saved, and every problem is reported in one response. The rules are:

            - `id` matches the published pattern and is at most 100 characters. It never changes.
            - Every value that comes from a fixed list is on that list in `GET /v1/lists`.
            - The details for a loan, a grant or equity investment are given only for a scheme of that type.
            - `amount.min` is not above `amount.max`, neither is below 0 or above 2,147,483,647, and `matchFundingPercent` is from 0 to 100.
            - `url` and `applicationUrl` are full web addresses that start with `https://`.
            - `reviewBy` is not before `checkedOn`.
            - `replacedBy` names another scheme that exists.
            - `eligibility` has at least one statement, and no more than 100.
            - `origin` says where the scheme came from: a `workbook` or the `validator`, with a `reference` of at most 500 characters that does not begin or end with a space, or `entered-by-hand`, without one.
            - Text values are not empty or only spaces, no list holds the same value twice, and no property is sent that the API does not recognise.
            - `areas.countries` and `areas.regions` are given by name, and `areas.localAuthorities` by the code of a district or unitary authority, as they are published. To cover a whole county, list its districts: `GET /v1/lists` gives the districts in each county.

            A scheme that passes these checks, but has an ID that is already used, is refused with 409. So is one with the ID of a scheme that is no longer held, because its history is kept.

            A property sent as `null`, an empty list, and an empty `areas` or `amount` all mean the same as leaving the property out. Remember that a scheme with no `areas` covers the whole of the UK, and one with no `sectors` is open to every sector.

            The service that made the change comes from the token, and the person from the `X-Changed-By` header.""";

    private static final String HISTORY_DESCRIPTION = """
            Returns every version of the scheme, newest first: what it said after each change, who made the change and when. Requires role `FUNDING_DATA__RW`, because it holds the work email addresses of staff.

            History cannot be changed or removed through the API. A scheme that was put in the database by an import, and not through the API, has a first version of kind `loaded`.""";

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

    @GetMapping("/{id}/history")
    @PreAuthorize("hasRole('" + Roles.WRITE + "')")
    @Operation(
            operationId = "getSchemeHistory",
            summary = "Get the history of a funding scheme",
            description = HISTORY_DESCRIPTION,
            responses = {
                @ApiResponse(responseCode = "200", description = "The scheme's history."),
                @ApiResponse(
                        responseCode = "401",
                        description = "The token is missing, has expired or is not recognised. A token with the write "
                                + "role signed by a key that cannot carry it is also refused this way.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "403",
                        description = "The token does not have the role this needs. Requires role " + Roles.WRITE,
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "404",
                        description = "There is no scheme with this identifier.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<SchemeHistory> getSchemeHistory(
            @Parameter(description = "The scheme's identifier. It does not change.", example = "start_up_loans_uk")
                    @PathVariable
                    String id) {
        // Not kept by the client, because it holds personal data.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(schemeService.getHistory(id));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('" + Roles.WRITE + "')")
    @Operation(
            operationId = "addScheme",
            summary = "Add a funding scheme",
            description = ADD_DESCRIPTION + "\n\nRequires role " + Roles.WRITE,
            requestBody =
                    @RequestBody(
                            required = true,
                            content =
                                    @Content(
                                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                                            schema = @Schema(implementation = NewScheme.class))),
            responses = {
                @ApiResponse(
                        responseCode = "201",
                        description = "The scheme was added. The body is the scheme as it is now published.",
                        headers =
                                @Header(
                                        name = HttpHeaders.LOCATION,
                                        description = "The address of the new scheme.",
                                        schema = @Schema(type = "string"))),
                @ApiResponse(
                        responseCode = "400",
                        description = "The scheme breaks one or more rules, the person was not given, or the request "
                                + "could not be read. Nothing was saved.",
                        content =
                                @Content(
                                        mediaType = PROBLEM_JSON,
                                        schema = @Schema(implementation = ValidationProblem.class))),
                @ApiResponse(
                        responseCode = "401",
                        description = "The token is missing, has expired or is not recognised. A token with the write "
                                + "role signed by a key that cannot carry it is also refused this way.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "403",
                        description = "The token does not have the role this needs. Requires role " + Roles.WRITE,
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "409",
                        description = "The scheme passes every check, but its ID is already used, or was used by a "
                                + "scheme that is no longer held. Nothing was saved.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "415",
                        description = "The request body is not sent as `application/json`.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<Scheme> addScheme(
            @Parameter(
                            description = "The work email address of the signed-in person who made the change. The API "
                                    + "cannot check it.",
                            required = true,
                            schema = @Schema(type = "string", format = "email", maxLength = 254))
                    @RequestHeader(name = ChangedBy.HEADER, required = false)
                    @Nullable String person,
            @org.springframework.web.bind.annotation.RequestBody JsonNode scheme,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        var changedBy = ChangedBy.of(token.getSubject(), token.getId(), person);
        Scheme added = schemeService.addScheme(scheme, changedBy);
        return ResponseEntity.created(URI.create("/v1/schemes/" + added.id()))
                .cacheControl(CacheControl.noStore())
                .body(added);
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
