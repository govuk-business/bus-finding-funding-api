package uk.gov.business.fundingdata.config;

import org.jspecify.annotations.Nullable;

/**
 * Who a request's token was for, kept with the request so that {@link RequestLogFilter} can log it.
 *
 * <p>The request log runs before security, and security has forgotten the token by the time the request log
 * writes its line. So {@link TokenDetailsFilter}, inside security, fills this in once the token has been
 * checked. It stays empty when there was no valid token.
 */
public final class TokenDetails {

    static final String ATTRIBUTE = TokenDetails.class.getName();

    private @Nullable String client;
    private @Nullable String tokenId;

    void record(@Nullable String client, @Nullable String tokenId) {
        this.client = client;
        this.tokenId = tokenId;
    }

    /** The client the token was issued to: its {@code sub} claim. */
    public @Nullable String client() {
        return client;
    }

    /** The token's own identifier: its {@code jti} claim. Identifies the token without revealing it. */
    public @Nullable String tokenId() {
        return tokenId;
    }
}
