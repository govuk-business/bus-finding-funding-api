package uk.gov.business.fundingdata.jpa.repository;

import jakarta.persistence.EntityManager;
import java.util.Collection;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.jpa.SchemeEntity;

/**
 * Saves changes to schemes, and the record of each change. The two are always called in one transaction, so
 * that there is never a change without a record of it. {@link SchemeRepository} reads the schemes.
 */
@Repository
public class SchemeWriter {

    private static final String RECORD_SQL = """
            insert into scheme_changes (scheme_id, change, service, token_id, person, scheme, source_type, checked_by)
            select s.id, :change, :service, :tokenId, :person, cast(:scheme as json), s.source_type, s.checked_by
            from schemes s
            where s.id = :id""";

    // The name Postgres gave the primary key of the schemes table.
    private static final String ID_CONSTRAINT = "schemes_pkey";

    private final EntityManager entityManager;
    private final JdbcClient jdbcClient;
    private final JsonMapper jsonMapper;

    public SchemeWriter(EntityManager entityManager, JdbcClient jdbcClient, JsonMapper jsonMapper) {
        this.entityManager = entityManager;
        this.jdbcClient = jdbcClient;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Adds a scheme. It is written to the database at once, so that it can be read back with SQL.
     *
     * @throws DuplicateKeyException if there is already a scheme with the same ID
     */
    public void add(SchemeEntity scheme) {
        try {
            entityManager.persist(scheme);
            entityManager.flush();
        } catch (ConstraintViolationException e) {
            if (ID_CONSTRAINT.equals(e.getConstraintName())) {
                throw new DuplicateKeyException("There is already a scheme with this ID", e);
            }
            throw e;
        }
    }

    /**
     * Makes any other change to a scheme wait until this transaction ends. Call it before reading the scheme, and
     * read the scheme with a query of its own. One query that did both could wait for another change to finish and
     * then count the history as it was before.
     *
     * <p>It is the kind of lock that lets another scheme name this one as its replacement in the meantime. With a
     * stronger one, two schemes that were each being changed to name the other would stop each other.
     *
     * @return whether there is a scheme with this ID
     */
    public boolean lock(String id) {
        return jdbcClient
                .sql("select id from schemes where id = :id for no key update")
                .param("id", id)
                .query(String.class)
                .optional()
                .isPresent();
    }

    /**
     * Replaces what is held about a scheme, apart from its type and its origin. It is written to the database at
     * once, so that it can be read back with SQL.
     *
     * @param scheme the scheme in the published format
     * @param areaCodes the codes of its areas, or null to leave them as they are
     */
    public void change(
            Scheme scheme,
            @Nullable Collection<String> areaCodes,
            @Nullable String sourceType,
            @Nullable String checkedBy) {
        entityManager.find(SchemeEntity.class, scheme.id()).change(scheme, areaCodes, sourceType, checkedBy);
        entityManager.flush();
    }

    /**
     * Records a change to a scheme.
     *
     * @param scheme the scheme as it is now published
     * @param change what kind of change it was: one of those the scheme_changes table allows
     * @param service the client the token was issued to
     * @param tokenId the token's own identifier
     * @param person the work email address of the person who made the change
     */
    public void record(Scheme scheme, String change, String service, String tokenId, String person) {
        int recorded = jdbcClient
                .sql(RECORD_SQL)
                .param("id", scheme.id())
                .param("change", change)
                .param("service", service)
                .param("tokenId", tokenId)
                .param("person", person)
                .param("scheme", jsonMapper.writeValueAsString(scheme))
                .update();
        // Stops the whole change, so that there is never one without a record of it.
        if (recorded != 1) {
            throw new IllegalStateException("The change to the scheme was not recorded");
        }
    }
}
