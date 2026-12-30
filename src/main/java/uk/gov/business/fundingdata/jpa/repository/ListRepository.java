package uk.gov.business.fundingdata.jpa.repository;

import java.sql.Array;
import java.sql.SQLException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uk.gov.business.fundingdata.dto.AreaGroup;
import uk.gov.business.fundingdata.dto.AreaValue;
import uk.gov.business.fundingdata.dto.ListValue;

/**
 * Reads the fixed lists from the database, so a value added by a migration is published without a change to
 * the code.
 */
@Repository
public class ListRepository {

    // A county has the districts in it. Every other area has none.
    private static final String AREAS_SQL = """
            select a.code, a.name, a.level,
              (select array_agg(cd.district_code order by cd.district_code)
               from county_districts cd
               where cd.county_code = a.code) as districts
            from areas a
            order by array_position(array['country', 'region', 'county', 'local-authority'], a.level), a.name, a.code""";

    private static final String AREA_GROUPS_SQL = """
            select g.code, g.name, g.kind,
              array(select m.local_authority_code
                    from area_group_members m
                    where m.group_code = g.code
                    order by m.local_authority_code) as local_authorities
            from area_groups g
            order by g.name, g.kind, g.code""";

    private final JdbcClient jdbcClient;

    public ListRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** The values on one list, in name order. */
    public List<ListValue> findValues(ListTable table) {
        // The table name is one of the fixed names in ListTable, never something a caller sent.
        return jdbcClient
                .sql("select code, name from " + table.getTableName() + " order by name, code")
                .query((rs, _) -> new ListValue(rs.getString("code"), rs.getString("name")))
                .list();
    }

    /** Every area: countries, then regions, counties and local authorities, each in name order. */
    public List<AreaValue> findAreas() {
        return jdbcClient
                .sql(AREAS_SQL)
                .query((rs, _) -> new AreaValue(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("level"),
                        strings(rs.getArray("districts"))))
                .list();
    }

    /** Every combined authority and metropolitan county, in name order. Of two with one name, the authority is first. */
    public List<AreaGroup> findAreaGroups() {
        return jdbcClient
                .sql(AREA_GROUPS_SQL)
                .query((rs, _) -> new AreaGroup(
                        rs.getString("code"), rs.getString("name"), rs.getString("kind"), List.of((String[])
                                rs.getArray("local_authorities").getArray())))
                .list();
    }

    private static @Nullable List<String> strings(@Nullable Array array) throws SQLException {
        return array == null ? null : List.of((String[]) array.getArray());
    }
}
