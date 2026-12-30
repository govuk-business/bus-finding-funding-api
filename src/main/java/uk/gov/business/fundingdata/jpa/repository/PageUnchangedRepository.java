package uk.gov.business.fundingdata.jpa.repository;

import java.time.LocalDate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Saves the last day each scheme's page was read and had not changed. {@link SchemeRepository} reads it, with the rest
 * of the scheme.
 */
@Repository
public class PageUnchangedRepository {

    private static final String SAVE_SQL = """
            insert into scheme_pages_unchanged (scheme_id, url, unchanged_on, service, token_id)
            values (:schemeId, :url, :unchangedOn, :service, :tokenId)
            on conflict (scheme_id) do update set
              url = excluded.url, unchanged_on = excluded.unchanged_on, recorded_at = excluded.recorded_at,
              service = excluded.service, token_id = excluded.token_id""";

    private final JdbcClient jdbcClient;

    public PageUnchangedRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Records the day, in place of the one held.
     *
     * @param url the page that was read
     * @param service the client the token was issued to
     * @param tokenId the token's own identifier
     */
    public void save(String schemeId, String url, LocalDate unchangedOn, String service, String tokenId) {
        jdbcClient
                .sql(SAVE_SQL)
                .param("schemeId", schemeId)
                .param("url", url)
                .param("unchangedOn", unchangedOn)
                .param("service", service)
                .param("tokenId", tokenId)
                .update();
    }
}
