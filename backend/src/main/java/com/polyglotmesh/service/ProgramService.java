package com.polyglotmesh.service;

import com.polyglotmesh.dto.ProgramRequest;
import com.polyglotmesh.exception.ProgramNotFoundException;
import com.polyglotmesh.exception.UnsupportedLanguageException;
import com.polyglotmesh.model.Language;
import com.polyglotmesh.model.Program;
import com.polyglotmesh.model.UserAccount;
import com.polyglotmesh.repository.ProgramRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Program management rules.
 *
 * <p>Every operation receives the authenticated account and scopes repository
 * access to its id. A missing program and another account's program are
 * intentionally indistinguishable: both raise {@link ProgramNotFoundException}
 * and become a 404.</p>
 */
@Service
public class ProgramService {

    private static final String COPY_SUFFIX = " (copy)";

    private final ProgramRepository programs;

    public ProgramService(ProgramRepository programs) {
        this.programs = programs;
    }

    @Transactional
    public Program create(UserAccount owner, ProgramRequest request) {
        Language language = resolveLanguage(request);
        Instant now = now();
        Program program = new Program(
                UUID.randomUUID(),
                request.title(),
                request.description(),
                request.sourceCode(),
                language,
                owner.id(),
                now,
                now);
        programs.insert(program);
        return program;
    }

    @Transactional(readOnly = true)
    public List<Program> list(UserAccount owner) {
        return programs.findByOwner(owner.id());
    }

    @Transactional(readOnly = true)
    public Program get(UserAccount owner, String rawId) {
        return findOwned(owner, rawId);
    }

    @Transactional
    public Program update(UserAccount owner, String rawId, ProgramRequest request) {
        UUID id = parseId(rawId);
        Program existing = programs.findByIdAndOwner(id, owner.id())
                .orElseThrow(ProgramNotFoundException::new);
        Language language = resolveLanguage(request);
        Instant updatedAt = nextTimestamp(existing.updatedAt());
        Program updated = new Program(
                existing.id(),
                request.title(),
                request.description(),
                request.sourceCode(),
                language,
                existing.owner(),
                existing.createdAt(),
                updatedAt);
        if (!programs.update(updated)) {
            throw new ProgramNotFoundException();
        }
        return updated;
    }

    @Transactional
    public void delete(UserAccount owner, String rawId) {
        UUID id = parseId(rawId);
        if (!programs.deleteByIdAndOwner(id, owner.id())) {
            throw new ProgramNotFoundException();
        }
    }

    @Transactional
    public Program duplicate(UserAccount owner, String rawId) {
        Program source = findOwned(owner, rawId);
        Instant now = now();
        Program copy = new Program(
                UUID.randomUUID(),
                duplicateTitle(source.title()),
                source.description(),
                source.sourceCode(),
                source.language(),
                owner.id(),
                now,
                now);
        programs.insert(copy);
        return copy;
    }

    private Program findOwned(UserAccount owner, String rawId) {
        UUID id = parseId(rawId);
        return programs.findByIdAndOwner(id, owner.id())
                .orElseThrow(ProgramNotFoundException::new);
    }

    private static Language resolveLanguage(ProgramRequest request) {
        return Language.fromId(request.language())
                .orElseThrow(() -> new UnsupportedLanguageException(request.language()));
    }

    private static UUID parseId(String rawId) {
        if (rawId == null) {
            throw new ProgramNotFoundException();
        }
        try {
            return UUID.fromString(rawId);
        } catch (IllegalArgumentException invalidId) {
            throw new ProgramNotFoundException();
        }
    }

    /**
     * H2 stores microsecond precision by default. Truncating before insert keeps
     * the create/update response identical to a subsequent database read.
     */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** Ensures a visible update always advances updatedAt even on a coarse clock. */
    private static Instant nextTimestamp(Instant previous) {
        Instant now = now();
        return now.isAfter(previous) ? now : previous.plusMillis(1);
    }

    private static String duplicateTitle(String title) {
        int maxBaseLength = ProgramRequest.MAX_TITLE_LENGTH - COPY_SUFFIX.length();
        String base = title.length() > maxBaseLength
                ? title.substring(0, maxBaseLength)
                : title;
        return base + COPY_SUFFIX;
    }
}
