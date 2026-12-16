package com.polyglotmesh.service;

import com.polyglotmesh.model.UserAccount;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/**
 * In-memory account store.
 *
 * <p>PolyglotMesh has no persistence layer yet. Rather than adding a database
 * migration on the authentication day, v1.0 keeps accounts in a concurrent map.
 * Registration is atomic ({@link ConcurrentMap#putIfAbsent}) so two concurrent
 * requests cannot create the same account. The trade-off is explicit: accounts
 * do not survive a restart and are not shared between instances. A durable
 * store is the documented next step.</p>
 */
@Component
public class UserStore {

    private final ConcurrentMap<String, UserAccount> users = new ConcurrentHashMap<>();

    /** Normalises an address so case and surrounding spaces cannot create duplicates. */
    public static String normaliseEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /** @return true when the account was added, false when the address already exists */
    public boolean add(UserAccount account) {
        return users.putIfAbsent(account.email(), account) == null;
    }

    public Optional<UserAccount> findByEmail(String email) {
        return Optional.ofNullable(users.get(normaliseEmail(email)));
    }

    public int count() {
        return users.size();
    }
}
