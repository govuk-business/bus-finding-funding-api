package uk.gov.business.fundingdata.jpa.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.SchemeOrigin;

/** Reads where each scheme came from. {@link SchemeWriter} saves it with the scheme. */
@Repository
public class OriginRepository {

    // A version's number is its place among the scheme's records, so the newest is how many there are.
    private static final String SELECT = """
            select s.id, s.name, s.status, s.origin_kind, s.origin_reference, s.source_type, s.checked_by,
              (select count(*) from scheme_changes c where c.scheme_id = s.id) as version
            from schemes s
            """;

    private static final String BY_FILTER_SQL = SELECT + """
            where (cast(:id as text) is null or s.id = :id)
              and (cast(:kind as text) is null or s.origin_kind = :kind)
              and (cast(:reference as text) is null or s.origin_reference = :reference)
            order by s.id""";

    private static final String BY_ID_SQL = SELECT + "where s.id = any(cast(:ids as text[]))";

    private final JdbcClient jdbcClient;

    public OriginRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** The schemes that match every filter, in order of identifier. A filter that is null matches every scheme. */
    public List<SchemeOrigin> findAll(@Nullable String id, @Nullable String kind, @Nullable String reference) {
        return jdbcClient
                .sql(BY_FILTER_SQL)
                .param("id", id, Types.VARCHAR)
                .param("kind", kind, Types.VARCHAR)
                .param("reference", reference, Types.VARCHAR)
                .query((rs, _) -> origin(rs))
                .list();
    }

    /** The schemes with these identifiers, in any order. One that is not held is left out. */
    public List<SchemeOrigin> findByIds(Collection<String> ids) {
        return jdbcClient
                .sql(BY_ID_SQL)
                .param("ids", ids.toArray(String[]::new))
                .query((rs, _) -> origin(rs))
                .list();
    }

    private static SchemeOrigin origin(ResultSet rs) throws SQLException {
        return new SchemeOrigin(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("status"),
                rs.getInt("version"),
                new Origin(rs.getString("origin_kind"), rs.getString("origin_reference")),
                rs.getString("source_type"),
                rs.getString("checked_by"));
    }
}
