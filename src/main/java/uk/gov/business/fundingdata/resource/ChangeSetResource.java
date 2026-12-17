package uk.gov.business.fundingdata.resource;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.ChangeSet;
import uk.gov.business.fundingdata.dto.ChangeSetResult;
import uk.gov.business.fundingdata.dto.Problem;
import uk.gov.business.fundingdata.dto.ValidationProblem;
import uk.gov.business.fundingdata.service.ChangeSetService;
import uk.gov.business.fundingdata.service.ChangedBy;
import uk.gov.business.fundingdata.service.WhoMadeChanges;

@RestController
@RequestMapping(path = "/v1/scheme-changes", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("hasRole('" + Roles.WRITE + "')")
@SecurityRequirement(name = OpenApiConfiguration.TOKEN_SECURITY_SCHEME)
@Tag(name = "Sets of changes")
public class ChangeSetResource {

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private static final String DESCRIPTION = """
            Adds and changes several schemes from one workbook together. The set is saved in full or not at all. Requires role `FUNDING_DATA__RW`. Schemes from the validator, or entered by hand, are added and changed one at a time.

            Send the set first with `mode` set to `check-only`. That runs every check and says what would be added, changed, closed and left the same, and which schemes of the workbook are not in the set. Nothing is saved. Show that to the person, and when they confirm, send the same set with `mode` set to `save`, giving each scheme the `version` that the check reported. The check reports no version for a new scheme, so send none.

            - Each item is a whole scheme, checked by the same rules as adding and changing one, but without `origin`, because the set has it. As for `PUT`, a published property that is left out has no value afterwards, so update the service that reads the workbook before a new property is given a value. A scheme whose ID is not used yet is added, with the set's origin. A scheme whose ID is used is changed, and must already have the set's origin: a set cannot touch a scheme from another source.
            - `replacedBy` can name a scheme that exists or one that is being added in the same set, in any order.
            - Closing a scheme is a change of its status, as for `PUT`. A scheme of the workbook that is not in the set is left alone, and is listed in `notInSet` so that the person can decide whether to close it.
            - When checking, `version` is ignored: the check always compares with what is held now.
            - When saving, `version` says what the person was shown. A scheme with a `version` must still be at that version. A scheme with none, or `null`, must still be new. If either is no longer so, nothing is saved and the response is 412, naming every such scheme with the code `out-of-date` or `already-exists`. Check the set again and show the person the new result. Versions are compared before the rules are checked. A `version` sent for a scheme that does not exist is a mistake in the request, because schemes are never deleted, and gets 400 with the code `not-found`.
            - An ID that was used by a scheme that is no longer held is refused with the code `identifier-used`, because the history of that scheme is kept.
            - A set holds at least 1 and at most 1,000 schemes, and each ID once.
            - Every problem with every scheme is reported in one response. Each error has the scheme's ID and a pointer into the request.
            - Each scheme added, changed or closed gets a row in its history, and the rows from one set share its `changeSetId`. A scheme that is the same as the one held gets none.""";

    private final ChangeSetService changeSetService;
    private final WhoMadeChanges whoMadeChanges;

    public ChangeSetResource(ChangeSetService changeSetService, WhoMadeChanges whoMadeChanges) {
        this.changeSetService = changeSetService;
        this.whoMadeChanges = whoMadeChanges;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            operationId = "sendSchemeChanges",
            summary = "Check or save several changes to schemes as one set",
            description = DESCRIPTION,
            requestBody =
                    @RequestBody(
                            required = true,
                            content =
                                    @Content(
                                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                                            schema = @Schema(implementation = ChangeSet.class))),
            responses = {
                @ApiResponse(
                        responseCode = "200",
                        description = "The set was checked, or saved. With `check-only`, the outcomes are what would "
                                + "happen."),
                @ApiResponse(
                        responseCode = "400",
                        description =
                                "One or more schemes in the set break a rule, or the set itself does, the person was "
                                        + "not given, or the request could not be read. Nothing was saved.",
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
                        responseCode = "412",
                        description = "One or more schemes have changed since the set was checked, or a new scheme's "
                                + "ID has been taken. Nothing was saved.",
                        content =
                                @Content(
                                        mediaType = PROBLEM_JSON,
                                        schema = @Schema(implementation = ValidationProblem.class))),
                @ApiResponse(
                        responseCode = "415",
                        description = "The request body is not sent as `application/json`.",
                        content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = Problem.class)))
            })
    public ResponseEntity<ChangeSetResult> sendSchemeChanges(
            @Parameter(
                            description = "The work email address of the signed-in person who made the change. The API "
                                    + "cannot check it. It is needed only when the API records who made each change, "
                                    + "which it does not do on Heroku. Otherwise it is not read.",
                            schema = @Schema(type = "string", format = "email", maxLength = 254))
                    @RequestHeader(name = ChangedBy.HEADER, required = false)
                    @Nullable String person,
            @org.springframework.web.bind.annotation.RequestBody JsonNode changeSet,
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt token) {
        var changedBy = whoMadeChanges.changedBy(token.getSubject(), token.getId(), person);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(changeSetService.send(changeSet, changedBy));
    }
}
