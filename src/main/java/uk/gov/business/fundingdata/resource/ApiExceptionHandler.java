package uk.gov.business.fundingdata.resource;

import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import uk.gov.business.fundingdata.dto.Problem;
import uk.gov.business.fundingdata.dto.ProblemError;
import uk.gov.business.fundingdata.dto.ValidationProblem;
import uk.gov.business.fundingdata.service.ApiException;
import uk.gov.business.fundingdata.service.ChangeSetOutOfDateException;
import uk.gov.business.fundingdata.service.IdentifierUsedException;
import uk.gov.business.fundingdata.service.InvalidChangeSetException;
import uk.gov.business.fundingdata.service.InvalidFilterException;
import uk.gov.business.fundingdata.service.InvalidPageUnchangedException;
import uk.gov.business.fundingdata.service.InvalidSchemeException;
import uk.gov.business.fundingdata.service.InvalidTypeException;
import uk.gov.business.fundingdata.service.InvalidVersionException;
import uk.gov.business.fundingdata.service.PersonNotGivenException;
import uk.gov.business.fundingdata.service.SchemeChangedException;
import uk.gov.business.fundingdata.service.SchemeExistsException;
import uk.gov.business.fundingdata.service.SchemeNotFoundException;
import uk.gov.business.fundingdata.service.UnknownFilterException;
import uk.gov.business.fundingdata.service.VersionNotGivenException;

/**
 * Turns errors into responses in the RFC 9457 problem format.
 *
 * <p>Spring raises some errors itself before a request reaches an endpoint: a path or a method the API does
 * not have, a response format it cannot send, a request body it cannot read.
 * {@link ResponseEntityExceptionHandler} gives each its proper status, and this class puts them into our
 * format. Without it they would all be reported as status 500, as if the API had failed.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String UNEXPECTED_TITLE = "Sorry, there is a problem with the API";
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * An error in the request. {@link ApiException} is a closed list, so the compiler checks that every
     * error on it is given a response here.
     */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<?> handleApiException(ApiException e) {
        return switch (e) {
            case UnknownFilterException _ -> problem(HttpStatus.BAD_REQUEST, "Unknown filter", e.getMessage());
            case ChangeSetOutOfDateException outOfDate ->
                problems(HttpStatus.PRECONDITION_FAILED, "Schemes have changed", e.getMessage(), outOfDate.getErrors());
            case IdentifierUsedException _ -> problem(HttpStatus.CONFLICT, "Identifier already used", e.getMessage());
            case InvalidChangeSetException invalid ->
                problems(HttpStatus.BAD_REQUEST, "The set has problems", e.getMessage(), invalid.getErrors());
            case InvalidFilterException _ -> problem(HttpStatus.BAD_REQUEST, "Invalid filter", e.getMessage());
            case InvalidPageUnchangedException invalid ->
                problems(HttpStatus.BAD_REQUEST, "The request has problems", e.getMessage(), invalid.getErrors());
            case InvalidTypeException _ -> problem(HttpStatus.BAD_REQUEST, "Invalid type", e.getMessage());
            case InvalidVersionException _ -> problem(HttpStatus.BAD_REQUEST, "Invalid version", e.getMessage());
            case InvalidSchemeException invalid ->
                problems(HttpStatus.BAD_REQUEST, "The scheme has problems", e.getMessage(), invalid.getErrors());
            case PersonNotGivenException _ -> problem(HttpStatus.BAD_REQUEST, "Person not given", e.getMessage());
            case SchemeChangedException _ ->
                problem(HttpStatus.PRECONDITION_FAILED, "Scheme has changed", e.getMessage());
            case SchemeExistsException _ -> problem(HttpStatus.CONFLICT, "Scheme already exists", e.getMessage());
            case SchemeNotFoundException _ -> problem(HttpStatus.NOT_FOUND, "Scheme not found", e.getMessage());
            case VersionNotGivenException _ ->
                problem(HttpStatus.PRECONDITION_REQUIRED, "Version needed", e.getMessage());
        };
    }

    /**
     * A caller who is not allowed is not answered here. The exception is passed on to Spring Security, which
     * answers in {@code ResourceServerConfiguration}: status 403 for a token without the role, and 401 for no
     * token. So every refusal is written in one place. Without this method, the catch-all below would report
     * it as a failure of the API.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public void leaveToSpringSecurity(AccessDeniedException e) {
        throw e;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Problem> handleUnexpected(Exception e) {
        log.error("Unexpected error", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, UNEXPECTED_TITLE, null);
    }

    // An error Spring raised itself. Only a failure of the API is logged as an error.
    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(
            Exception e, @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.is5xxServerError()) {
            log.error("Unexpected error", e);
        }
        return super.handleExceptionInternal(e, body, headers, statusCode, request);
    }

    // Replaces Spring's own problem response with ours. The headers are kept: they say which methods or
    // formats the API does have.
    @Override
    protected ResponseEntity<Object> createResponseEntity(
            @Nullable Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        var status = HttpStatus.valueOf(statusCode.value());
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new Problem(status, title(status)));
    }

    // The status's own name, as a sentence: "Not found", "Method not allowed", "Not acceptable".
    private static String title(HttpStatus status) {
        if (status.is5xxServerError()) {
            return UNEXPECTED_TITLE;
        }
        String name = status.getReasonPhrase().toLowerCase(Locale.ROOT);
        return name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }

    private static ResponseEntity<ValidationProblem> problems(
            HttpStatus status, String title, String detail, List<ProblemError> errors) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ValidationProblem(status, title, detail, errors));
    }

    private static ResponseEntity<Problem> problem(HttpStatus status, String title, @Nullable String detail) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new Problem(status, title, detail));
    }
}
