package uk.gov.business.fundingdata.service;

/**
 * An error in a request, which the API reports to the client that made it.
 *
 * <p>The list of these is closed. Add a new one here, and the compiler then asks {@code ApiExceptionHandler}
 * for the response it gets, so none can be left to be reported as a failure of the API.
 */
public abstract sealed class ApiException extends RuntimeException
        permits ChangeSetOutOfDateException,
                IdentifierUsedException,
                InvalidChangeSetException,
                InvalidFilterException,
                InvalidPageUnchangedException,
                InvalidSchemeException,
                InvalidTypeException,
                InvalidVersionException,
                PersonNotGivenException,
                SchemeChangedException,
                SchemeExistsException,
                SchemeNotFoundException,
                UnknownFilterException,
                VersionNotGivenException {

    protected ApiException(String message) {
        super(message);
    }
}
