package uk.gov.business.fundingdata.jpa.repository;

import jakarta.persistence.EntityManager;
import java.sql.Types;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.hibernate.Session;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.jpa.SchemeEntity;

/**
 * Saves changes to schemes, and the record of each change. The two are always called in one transaction, so
 * that there is never a change without a record of it. {@link SchemeRepository} reads the schemes.
 */
@Repository
public class SchemeWriter {

    private static final String RECORD_SQL = """
            insert into scheme_changes
              (scheme_id, change, service, token_id, person, change_set_id, scheme, source_type, checked_by)
            select s.id, c.change, :service, :tokenId, :person, :changeSetId, cast(c.scheme as json),
              s.source_type, s.checked_by
            from unnest(cast(:ids as text[]), cast(:changes as text[]), cast(:schemes as text[]))
              with ordinality as c (id, change, scheme, position)
            join schemes s on s.id = c.id
            order by c.position""";

    // The name Postgres gave the primary key of the schemes table.
    private static final String ID_CONSTRAINT = "schemes_pkey";

    /**
     * A change to be recorded.
     *
     * @param scheme the scheme as it is now published
     * @param kind what kind of change it was: one of those the scheme_changes table allows
     */
    public record Change(Scheme scheme, String kind) {}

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
        addAll(List.of(scheme));
    }

    /**
     * Adds several schemes, any of which can be replaced by another of them.
     *
     * @throws DuplicateKeyException if there is already a scheme with the same ID as one of them
     */
    public void addAll(Collection<SchemeEntity> schemes) {
        // In order of ID, so that two sets being saved at once cannot each wait for the other.
        var ordered = new TreeMap<String, SchemeEntity>();
        schemes.forEach(scheme -> ordered.put(scheme.getId(), scheme));
        // The database needs a scheme to be there before another can name it. Two can name each other.
        var replacedLater = new HashMap<SchemeEntity, String>();
        for (SchemeEntity scheme : ordered.values()) {
            String replacedBy = scheme.getReplacedBy();
            if (replacedBy != null && ordered.containsKey(replacedBy)) {
                replacedLater.put(scheme, replacedBy);
                scheme.setReplacedBy(null);
            }
        }
        try {
            ordered.values().forEach(entityManager::persist);
            entityManager.flush();
            if (!replacedLater.isEmpty()) {
                replacedLater.forEach(SchemeEntity::setReplacedBy);
                entityManager.flush();
            }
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
        return !lock(List.of(id)).isEmpty();
    }

    /**
     * Does the same for several schemes. They are locked in order of ID, so that two sets being saved at once cannot
     * each wait for the other.
     *
     * <p>It also stops a copy from the old API until this transaction ends, even if none of the schemes is held.
     *
     * @return the IDs of the schemes that are held
     */
    public Set<String> lock(Collection<String> ids) {
        return jdbcClient
                .sql("select id from schemes where id = any(cast(:ids as text[])) order by id for no key update")
                .param("ids", ids.toArray(String[]::new))
                .query(String.class)
                .set();
    }

    /**
     * Reads several schemes together, so that {@link #change} finds them without a query for each.
     *
     * @param ids schemes that are held
     */
    public void prepareToChange(Collection<String> ids) {
        entityManager.unwrap(Session.class).findMultiple(SchemeEntity.class, List.copyOf(ids));
    }

    /**
     * Replaces what is held about a scheme, apart from its type and its origin. Call {@link #write} before reading it
     * back with SQL.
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
    }

    /** Writes every change so far to the database, so that it can be read back with SQL. */
    public void write() {
        entityManager.flush();
    }

    /**
     * Records a change to one scheme that was made on its own.
     *
     * @param service the client the token was issued to
     * @param tokenId the token's own identifier
     * @param person the work email address of the person who made the change, or null when people are not recorded
     */
    public void record(Change change, String service, String tokenId, @Nullable String person) {
        recordAll(List.of(change), service, tokenId, person, null);
    }

    /**
     * Records changes to several schemes, with one query.
     *
     * @param changeSetId the set of changes they were saved in, or null for a change made on its own
     */
    public void recordAll(
            List<Change> changes, String service, String tokenId, @Nullable String person, @Nullable UUID changeSetId) {
        int recorded = jdbcClient
                .sql(RECORD_SQL)
                .param(
                        "ids",
                        changes.stream().map(change -> change.scheme().id()).toArray(String[]::new))
                .param("changes", changes.stream().map(Change::kind).toArray(String[]::new))
                .param(
                        "schemes",
                        changes.stream()
                                .map(change -> recorded(change.scheme()))
                                .toArray(String[]::new))
                .param("service", service)
                .param("tokenId", tokenId)
                .param("person", person)
                .param("changeSetId", changeSetId, Types.OTHER)
                .update();
        // Stops the whole change, so that there is never one without a record of it.
        if (recorded != changes.size()) {
            throw new IllegalStateException("A change to a scheme was not recorded");
        }
    }

    // The history is of what people changed. The day a page was last found unchanged is held beside the scheme.
    private String recorded(Scheme scheme) {
        ObjectNode json = jsonMapper.valueToTree(scheme);
        json.remove("pageUnchangedOn");
        return jsonMapper.writeValueAsString(json);
    }
}
