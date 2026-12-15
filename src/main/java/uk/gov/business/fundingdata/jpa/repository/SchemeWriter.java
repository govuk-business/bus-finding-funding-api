package uk.gov.business.fundingdata.jpa.repository;

import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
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
     * Records that a scheme was added.
     *
     * @param scheme the scheme as it is now published
     * @param service the client the token was issued to
     * @param tokenId the token's own identifier
     * @param person the work email address of the person who made the change
     */
    public void recordAdded(Scheme scheme, String service, String tokenId, String person) {
        int recorded = jdbcClient
                .sql(RECORD_SQL)
                .param("id", scheme.id())
                .param("change", "added")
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
