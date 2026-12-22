package com.supportflow.directory;

import org.jspecify.annotations.Nullable;
import com.supportflow.web.CustomerTier;
import com.supportflow.web.Role;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Users of the current tenant (bind TenantContext first), from the local copy. A user created a moment ago may not
 * be here yet (eventual consistency): callers treat "not found" as "Unknown" or ask the client to retry.
 */
@Service
public class UserDirectory {

    private final DirectoryUserRepository users;

    UserDirectory(DirectoryUserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public Optional<Person> findById(UUID id) {
        return users.findById(id).map(DirectoryUser::toPerson);
    }

    /** One query for many ids, e.g. author names on a page of tickets (avoids N+1 queries). */
    @Transactional(readOnly = true)
    public Map<UUID, Person> findAllById(Collection<UUID> ids) {
        return users.findAllById(ids).stream().map(DirectoryUser::toPerson)
                .collect(Collectors.toMap(Person::id, Function.identity()));
    }

    @Transactional(readOnly = true)
    public List<Person> listUsers() {
        return users.findAllByOrderByNameAsc().stream().map(DirectoryUser::toPerson).toList();
    }

    /** Call inside TenantContext. Idempotent: a repeated or replayed message just writes the same values again. */
    @Transactional
    void upsert(UUID userId, String username, @Nullable String email, String name, Role role, CustomerTier tier) {
        DirectoryUser user = users.findById(userId).orElseGet(() -> new DirectoryUser(userId));
        user.update(username, email, name, role, tier);
        users.save(user);
    }
}
