package uk.gov.business.fundingdata.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs one line for each request: the request's identifier, method, path, filters, status, how long it took, and
 * the client and token identifier from the token, if it had a valid one. See "Logs" in README.md.
 *
 * <p>It never logs the token, any other header, or the caller's IP address, which is personal data. The platform
 * in front of the API logs IP addresses where they are needed.
 *
 * <p>It runs first, so that a request refused by any later filter or by security is logged too. Health checks
 * that pass are not logged, because a load balancer makes them every few seconds.
 *
 * <p>The request's identifier comes from the {@code X-Request-Id} header, which Heroku's router and Find funding
 * send, so a line here can be matched to theirs. Without one, or with one that is not a plain identifier, a new
 * one is made. It is sent back in the same header, and added to every other line logged during the request.
 */
@Component
@ConditionalOnWebApplication
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    /** The name the request's identifier has in every log line, from the Elastic Common Schema. */
    public static final String REQUEST_ID_KEY = "http.request.id";

    private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);

    // Letters, numbers, dots, hyphens and underscores only, so a caller cannot add anything else to the logs.
    private static final Pattern PLAIN_ID = Pattern.compile("[A-Za-z0-9._-]{1,128}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestId = requestId(request.getHeader(REQUEST_ID_HEADER));
        var tokenDetails = new TokenDetails();
        request.setAttribute(TokenDetails.ATTRIBUTE, tokenDetails);
        response.setHeader(REQUEST_ID_HEADER, requestId);

        long started = System.nanoTime();
        boolean failed = true;
        MDC.put(REQUEST_ID_KEY, requestId);
        try {
            filterChain.doFilter(request, response);
            failed = false;
        } finally {
            // An error that escaped every handler becomes status 500, whatever the response said so far.
            int status = failed ? 500 : response.getStatus();
            if (!isPassingHealthCheck(request, status)) {
                log(request, status, System.nanoTime() - started, tokenDetails);
            }
            MDC.remove(REQUEST_ID_KEY);
        }
    }

    private static String requestId(@Nullable String header) {
        return header != null && PLAIN_ID.matcher(header).matches()
                ? header
                : UUID.randomUUID().toString();
    }

    private static boolean isPassingHealthCheck(HttpServletRequest request, int status) {
        return request.getRequestURI().startsWith("/health") && status < 400;
    }

    private static void log(HttpServletRequest request, int status, long durationNanos, TokenDetails tokenDetails) {
        var line = log.atInfo()
                .addKeyValue("http.request.method", request.getMethod())
                .addKeyValue("url.path", request.getRequestURI())
                .addKeyValue("http.response.status_code", status)
                .addKeyValue("event.duration", durationNanos);
        // The filters on a list of schemes. They say what was asked for, and hold nothing personal.
        if (request.getQueryString() != null) {
            line = line.addKeyValue("url.query", request.getQueryString());
        }
        if (tokenDetails.client() != null) {
            line = line.addKeyValue("user.name", tokenDetails.client()).addKeyValue("token.id", tokenDetails.tokenId());
        }
        line.log("{} {} {} in {} ms", request.getMethod(), request.getRequestURI(), status, durationNanos / 1_000_000);
    }
}
