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
import jakarta.servlet.http.HttpServletResponse;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.ChangedScheme;
import uk.gov.business.fundingdata.dto.NewScheme;
import uk.gov.business.fundingdata.dto.PageUnchanged;
import uk.gov.business.fundingdata.dto.Problem;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeAtVersion;
import uk.gov.business.fundingdata.dto.SchemeHistory;
import uk.gov.business.fundingdata.dto.SchemeList;
import uk.gov.business.fundingdata.dto.ValidationProblem;
import uk.gov.business.fundingdata.service.ChangedBy;
import uk.gov.business.fundingdata.service.PageUnchangedService;
import uk.gov.business.fundingdata.service.SchemeService;
import uk.gov.business.fundingdata.service.SchemeVersionNumber;
import uk.gov.business.fundingdata.service.UnknownFilterException;
import uk.gov.business.fundingdata.service.WhoMadeChanges;

@RestController
@RequestMapping(path = "/v1/schemes", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("hasRole('" + Roles.READ + "')")
@SecurityRequirement(name = OpenApiConfiguration.TOKEN_SECURITY_SCHEME)
@Tag(name = "Schemes")
public class SchemeResource {

    /** The filters a list of schemes takes. Only these are written to the request log. */
    public static final List<String> FILTERS = List.of("type", "sector", "purpose");

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    // Only the client that asked can keep a response. A shared cache must not give it to another caller.
    private static final String FOR_FIVE_MINUTES = "private, max-age=300";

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

            The service that made the change comes from the token, and the person from the `X-Changed-By` header. The \
            person is recorded only when the API records who made each change, which it does not do on Heroku.""";

    private static final String CHANGE_DESCRIPTION = """
            Replaces a scheme with the one sent.

            Send the whole scheme, not only what has changed. A published property that is left out has no value afterwards. So start from the scheme as you read it, change what needs changing, and send everything back, including any property you do not recognise. The API knows every property it publishes, so it accepts them all.

            To close a scheme, change its `status` to `closed-cyclical` or `closed-permanent`, set `statusCheckedOn`, and set `replacedBy` if another scheme takes over. A scheme is never deleted, so `DELETE` is refused with 405.

            Read the scheme first and send its `ETag` back in `If-Match`. If the scheme has changed since it was read, nothing is saved and the response is 412: read it again, and make the change to the new copy. Read it straight from the API, not from a copy kept for 5 minutes.

            The rules for adding a scheme apply, and also:

            - `id` must be the ID in the address.
            - `type` cannot change. A loan that becomes a grant is a new scheme, and the old one is closed with `replacedBy` set.
            - `origin` never changes. Left out, or sent as `null`, it is kept as it is: it cannot be cleared. If it is sent with a value, that must be the scheme's origin.
            - `sourceType` and `checkedBy` are kept as they are when they are left out, because they are not in the published format. Send `null` to clear one. `GET /v1/scheme-origins` gives the values held. \
            When the API does not record who made each change, as on Heroku, `checkedBy` is not kept, and one held from \
            before is cleared by the scheme's next change, even if nothing else changes.

            If the scheme sent is the same as the one held, nothing is saved, the version stays the same and no history is recorded. The comparison is with the scheme as published, and with `sourceType` and `checkedBy` if they are sent. A scheme held for a whole county stays held that way until its `areas` change. If the county has no districts left, the scheme is published with an empty `areas`. Here that does not mean the same as leaving `areas` out: sent back empty, it keeps the scheme for that county, and left out or `null`, it opens the scheme to the whole of the UK.

            The checks are made in this order, and the first that fails is the answer: the token (401), its role (403), the format of the request (415), whether the body can be read (400), the `X-Changed-By` header (400, and only when the API records who made each change), the `If-Match` header (428 if missing, 400 if it is not a version), whether the scheme exists (404), its version (412), and then every rule together (400).""";

    private static final String ETAG_DESCRIPTION =
            "The scheme's version, a whole number in double quotes. It goes up by 1 each time a change is saved.";

    private static final String HISTORY_DESCRIPTION = """
            Returns every version of the scheme, newest first: what it said after each change, who made the change and when. Requires role `FUNDING_DATA__RW`, because it holds the work email addresses of staff.

            History cannot be changed or removed through the API. A scheme that was put in the database by an import, and not through the API, has a first version of kind `loaded`.""";

    private final SchemeService schemeService;
    private final PageUnchangedService pageUnchangedService;
    private final WhoMadeChanges whoMadeChanges;

    public SchemeResource(
            SchemeService schemeService, PageUnchangedService pageUnchangedService, WhoMadeChanges whoMadeChanges) {
        this.schemeService = schemeService;
        this.pageUnchangedService = pageUnchangedService;
        this.whoMadeChanges = whoMadeChanges;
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

        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, FOR_FIVE_MINUTES)
                .body(schemeService.getSchemes(
                        values(request, "type"), values(request, "sector"), values(request, "purpose")));
    }

    @GetMapping("/{id}")
    @Operation(
            operationId = "getScheme",
            summary = "Get one funding scheme",
            description =
                    "Requires role " + Roles.READ
                            + ". The `ETag` header gives the scheme's version. Send it back in `If-Match` to change the scheme.",
            responses = {
                @ApiResponse(
                        responseCode = "200",
                        description = "The scheme.",
                        headers =
                                @Header(
                                        name = HttpHeaders.ETAG,
                                        description = ETAG_DESCRIPTION,
                                        schema = @Schema(type = "string", example = "\"4\""))),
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
    public Scheme getScheme(
            @Parameter(description = "The scheme's identifier. It does not change.", example = "start_up_loans_uk")
                    @PathVariable
                    String id,
            @Parameter(hidden = true) HttpServletResponse response) {
        SchemeAtVersion scheme = schemeService.getScheme(id);
        // Not a ResponseEntity, which would make Spring answer 304 (not modified) to a client that already has this
        // version. If a migration fills in a new property before the code that publishes it is live, a client that read
        // a scheme in between would never be sent the property. The guidelines say how to avoid that.
        response.setHeader(HttpHeaders.ETAG, SchemeVersionNumber.quoted(scheme.version()));
        response.setHeader(HttpHeaders.CACHE_CONTROL, FOR_FIVE_MINUTES);
        return scheme.scheme();
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('" + Roles.WRITE + "')")
    @Operation(
            operationId = "changeScheme",
            summary = "Change or close a funding scheme",
            description = CHANGE_DESCRIPTION + "\n\nRequires role " + Roles.WRITE,
            requestBody =
                    @RequestBody(
                            required = true,
                            content =
                                    @Content(
                                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                                            schema = @Schema(implementation = ChangedScheme.class))),
            responses = {
                @ApiResponse(
                        responseCode = "200",
                        description =
                                "The scheme was changed, or was already the same. The body is the scheme as it is "
                                        + "now published. It has no `ETag`: read the scheme again before making another change."),
                @ApiResponse(
                        responseCode = "400",
                        description =
                                "The scheme breaks one or more rules, the person was not given, the version is not "
                                        + "a version, or the request could not be read. Nothing was saved.",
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
                        responseCode = "404",
                        description = "There is no scheme with this identifier.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "412",
                        description = "The scheme has changed since it was read. Nothing was saved.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "415",
                        description = "The request body is not sent as `application/json`.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "428",
                        description = "The request has no `If-Match` header. Nothing was saved.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<Scheme> changeScheme(
            @Parameter(description = "The scheme's identifier. It does not change.", example = "start_up_loans_uk")
                    @PathVariable
                    String id,
            @Parameter(
                            description =
                                    "The `ETag` the scheme had when it was read. Without this header the response is "
                                            + "428, and with an out-of-date one it is 412. Anything that is not one version in "
                                            + "double quotes, such as `*`, gets 400.",
                            required = true,
                            schema = @Schema(type = "string", example = "\"4\""))
                    @RequestHeader(name = HttpHeaders.IF_MATCH, required = false)
                    @Nullable String ifMatch,
            @Parameter(
                            description = "The work email address of the signed-in person who made the change. The API "
                                    + "cannot check it. It is needed only when the API records who made each change, "
                                    + "which it does not do on Heroku. Otherwise it is not read.",
                            schema = @Schema(type = "string", format = "email", maxLength = 254))
                    @RequestHeader(name = ChangedBy.HEADER, required = false)
                    @Nullable String person,
            @org.springframework.web.bind.annotation.RequestBody JsonNode scheme,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        var changedBy = whoMadeChanges.changedBy(token.getSubject(), token.getId(), person);
        int version = SchemeVersionNumber.from(ifMatch);
        SchemeAtVersion changed = schemeService.changeScheme(id, version, scheme, changedBy);
        // With no ETag. The HTTP standard (RFC 9110, section 9.3.4) allows one only if what was sent was saved exactly
        // as it was, and lists are put in order. A client reads the scheme again before it makes another change.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(changed.scheme());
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
                        headers = {
                            @Header(
                                    name = HttpHeaders.LOCATION,
                                    description = "The address of the new scheme.",
                                    schema = @Schema(type = "string")),
                            @Header(
                                    name = HttpHeaders.ETAG,
                                    description = "The version of a scheme that has just been added.",
                                    schema = @Schema(type = "string", example = "\"1\""))
                        }),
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
                                    + "cannot check it. It is needed only when the API records who made each change, "
                                    + "which it does not do on Heroku. Otherwise it is not read.",
                            schema = @Schema(type = "string", format = "email", maxLength = 254))
                    @RequestHeader(name = ChangedBy.HEADER, required = false)
                    @Nullable String person,
            @org.springframework.web.bind.annotation.RequestBody JsonNode scheme,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        var changedBy = whoMadeChanges.changedBy(token.getSubject(), token.getId(), person);
        SchemeAtVersion added = schemeService.addScheme(scheme, changedBy);
        return ResponseEntity.created(URI.create("/v1/schemes/" + added.scheme().id()))
                .eTag(SchemeVersionNumber.quoted(added.version()))
                .cacheControl(CacheControl.noStore())
                .body(added.scheme());
    }

    @PutMapping(path = "/{id}/page-unchanged", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('" + Roles.PAGE_UNCHANGED + "')")
    @Operation(
            operationId = "recordPageUnchanged",
            summary = "Record that a scheme's page has not changed",
            description = "For a service that reads the page of each scheme and compares it with the time before. Sets "
                    + "`pageUnchangedOn`. It is not a change to the scheme: its version and its history stay as they "
                    + "are, and so do `checkedOn` and `reviewBy`. Sending the same day again does no harm. Requires "
                    + "role " + Roles.PAGE_UNCHANGED,
            requestBody =
                    @RequestBody(
                            required = true,
                            content = @Content(schema = @Schema(implementation = PageUnchanged.class))),
            responses = {
                @ApiResponse(responseCode = "204", description = "The day has been recorded."),
                @ApiResponse(
                        responseCode = "400",
                        description = "The day is in the future or before the one held, the page is not the one the "
                                + "scheme has now, or the request could not be read. Nothing was saved.",
                        content =
                                @Content(
                                        mediaType = PROBLEM_JSON,
                                        schema = @Schema(implementation = ValidationProblem.class))),
                @ApiResponse(
                        responseCode = "401",
                        description = "The token is missing, has expired or is not recognised. A token with this role "
                                + "signed by a key that cannot carry it is also refused this way.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "403",
                        description =
                                "The token does not have the role this needs. Requires role " + Roles.PAGE_UNCHANGED,
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "404",
                        description = "There is no scheme with this identifier.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class))),
                @ApiResponse(
                        responseCode = "415",
                        description = "The request body is not sent as `application/json`.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<Void> recordPageUnchanged(
            @Parameter(description = "The scheme's identifier.") @PathVariable String id,
            @org.springframework.web.bind.annotation.RequestBody JsonNode pageUnchanged,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        pageUnchangedService.record(id, pageUnchanged, token.getSubject(), token.getId());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    // A filter's values, whether it was given once or repeated. A value is not split at commas.
    private static List<String> values(HttpServletRequest request, String filter) {
        String[] values = request.getParameterValues(filter);
        return values == null
                ? List.of()
                : Stream.of(values).filter(value -> !value.isEmpty()).toList();
    }
}
