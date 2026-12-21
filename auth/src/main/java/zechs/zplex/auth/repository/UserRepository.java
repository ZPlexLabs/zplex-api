package zechs.zplex.auth.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import zechs.zplex.auth.model.User;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, String> {
    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    List<User> findByOrderByUsernameAsc(Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.username = :username")
    Optional<User> lockByUsername(String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.accountId = :accountId")
    Optional<User> lockByAccountId(UUID accountId);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select u from User u where u.accountId = :accountId")
    Optional<User> shareLockByAccountId(UUID accountId);

    @Query(value = """
            SELECT u.* FROM users u JOIN auth_sessions s ON s.account_id = u.account_id
            WHERE u.account_id = :accountId AND s.id = :sessionId
              AND s.revoked_at IS NULL AND s.expires_at > statement_timestamp()
            """, nativeQuery = true)
    Optional<User> findActiveSessionUser(UUID accountId, UUID sessionId);
}