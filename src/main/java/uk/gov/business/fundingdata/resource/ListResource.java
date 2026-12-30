package uk.gov.business.fundingdata.resource;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.business.fundingdata.config.OpenApiConfiguration;
import uk.gov.business.fundingdata.constants.Roles;
import uk.gov.business.fundingdata.dto.Lists;
import uk.gov.business.fundingdata.dto.Problem;
import uk.gov.business.fundingdata.service.ListService;
import uk.gov.business.fundingdata.service.UnknownFilterException;

@RestController
@RequestMapping(path = "/v1/lists", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("hasRole('" + Roles.READ + "')")
@SecurityRequirement(name = OpenApiConfiguration.TOKEN_SECURITY_SCHEME)
@Tag(name = "Lists")
public class ListResource {

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    private final ListService listService;

    public ListResource(ListService listService) {
        this.listService = listService;
    }

    @GetMapping
    @Operation(
            operationId = "getLists",
            summary = "Get the allowed values",
            description = "Returns every fixed list that the values in a scheme come from, such as the sectors "
                    + "and the areas, with the code and name of each value. Use it to check a scheme before "
                    + "sending it, or to offer people the choices. Also returns the combined authorities and "
                    + "metropolitan counties, to find the local authorities in each. Requires role " + Roles.READ,
            responses = {
                @ApiResponse(responseCode = "200", description = "The lists."),
                @ApiResponse(
                        responseCode = "400",
                        description = "The request has a filter. This endpoint takes none.",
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
    public ResponseEntity<Lists> getLists(HttpServletRequest request) {
        // As with the schemes, a filter that is not recognised is an error, not ignored. Here that is any
        // filter, so a caller is not left thinking they were sent part of the lists.
        var filters = request.getParameterMap().keySet();
        if (!filters.isEmpty()) {
            throw new UnknownFilterException(List.of(), List.copyOf(filters));
        }

        // The lists change only when a migration adds a value, so the client that asked can keep them for
        // longer than a scheme. A shared cache must not give them to another caller.
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(listService.getLists());
    }
}
