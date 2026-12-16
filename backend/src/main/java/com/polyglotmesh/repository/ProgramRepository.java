package com.polyglotmesh.repository;

import com.polyglotmesh.model.Language;
import com.polyglotmesh.model.Program;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * JDBC persistence for saved programs.
 *
 * <p>Every statement is parameterized and every read, update and delete is
 * scoped by {@code owner_id}. The repository never builds SQL from request
 * values, so titles, descriptions and source code are data and nothing more.</p>
 */
@Repository
public class ProgramRepository {

    private static final String COLUMNS =
            "id, title, description, source_code, language, owner_id, created_at, updated_at";

    private final JdbcTemplate jdbcTemplate;

    public ProgramRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(Program program) {
        jdbcTemplate.update(
                "INSERT INTO programs (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                program.id().toString(),
                program.title(),
                program.description(),
                program.sourceCode(),
                program.language().id(),
                program.owner().toString(),
                timestamp(program.createdAt()),
                timestamp(program.updatedAt()));
    }

    public List<Program> findByOwner(UUID owner) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM programs WHERE owner_id = ? "
                        + "ORDER BY updated_at DESC, created_at DESC, id DESC",
                ProgramRepository::mapRow,
                owner.toString());
    }

    public Optional<Program> findByIdAndOwner(UUID id, UUID owner) {
        List<Program> matches = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM programs WHERE id = ? AND owner_id = ?",
                ProgramRepository::mapRow,
                id.toString(),
                owner.toString());
        return matches.stream().findFirst();
    }

    /** @return true when the row existed for this owner and was updated */
    public boolean update(Program program) {
        int rows = jdbcTemplate.update(
                "UPDATE programs SET title = ?, description = ?, source_code = ?, "
                        + "language = ?, updated_at = ? WHERE id = ? AND owner_id = ?",
                program.title(),
                program.description(),
                program.sourceCode(),
                program.language().id(),
                timestamp(program.updatedAt()),
                program.id().toString(),
                program.owner().toString());
        return rows > 0;
    }

    /** @return true when the row existed for this owner and was deleted */
    public boolean deleteByIdAndOwner(UUID id, UUID owner) {
        int rows = jdbcTemplate.update(
                "DELETE FROM programs WHERE id = ? AND owner_id = ?",
                id.toString(),
                owner.toString());
        return rows > 0;
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Program mapRow(ResultSet rs, int rowNum) throws SQLException {
        OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
        OffsetDateTime updatedAt = rs.getObject("updated_at", OffsetDateTime.class);
        return new Program(
                UUID.fromString(rs.getString("id")),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("source_code"),
                Language.fromId(rs.getString("language"))
                        .orElseThrow(() -> new IllegalStateException(
                                "Stored program has an unknown language.")),
                UUID.fromString(rs.getString("owner_id")),
                createdAt.toInstant(),
                updatedAt.toInstant());
    }
}
