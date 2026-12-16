package uk.gov.business.fundingdata.jpa.repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.dto.SchemeVersion;

/** Reads the record of each change to a scheme. {@link SchemeWriter} writes it. */
@Repository
public class SchemeHistoryRepository {

    // A version's number is its place among the scheme's records. They are only ever added, so it never changes.
    private static final String HISTORY_SQL = """
            select row_number() over (order by id) as version, change, changed_at, service, token_id, person,
              change_set_id, source_type, checked_by, scheme
            from scheme_changes
            where scheme_id = :id
            order by id desc""";

    private final JdbcClient jdbcClient;
    private final ObjectReader schemeReader;

    public SchemeHistoryRepository(JdbcClient jdbcClient, JsonMapper jsonMapper) {
        this.jdbcClient = jdbcClient;
        // Numbers are kept exactly as they were written.
        this.schemeReader =
                jsonMapper.readerForMapOf(Object.class).with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    /** Whether any change to a scheme with this identifier has been recorded, even if it is no longer held. */
    public boolean exists(String id) {
        return jdbcClient
                .sql("select exists (select 1 from scheme_changes where scheme_id = :id)")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    /** Which of these identifiers were used by a scheme that is no longer held. Its history is kept. */
    public Set<String> findUsed(Collection<String> ids) {
        return jdbcClient
                .sql("""
                        select distinct scheme_id from scheme_changes c
                        where scheme_id = any(cast(:ids as text[]))
                          and not exists (select 1 from schemes where id = c.scheme_id)""")
                .param("ids", ids.toArray(String[]::new))
                .query(String.class)
                .set();
    }

    /** Every version of a scheme, newest first. Empty if no change to it has been recorded. */
    public List<SchemeVersion> findVersions(String id) {
        return jdbcClient
                .sql(HISTORY_SQL)
                .param("id", id)
                .query((rs, _) -> new SchemeVersion(
                        rs.getInt("version"),
                        rs.getString("change"),
                        rs.getObject("changed_at", OffsetDateTime.class).toInstant(),
                        rs.getString("service"),
                        rs.getString("token_id"),
                        rs.getString("person"),
                        rs.getObject("change_set_id", UUID.class),
                        rs.getString("source_type"),
                        rs.getString("checked_by"),
                        schemeReader.readValue(rs.getString("scheme"))))
                .list();
    }
}
