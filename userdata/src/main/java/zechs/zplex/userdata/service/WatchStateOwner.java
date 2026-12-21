package zechs.zplex.userdata.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.repository.UserRepository;

import java.util.UUID;

@Component
class WatchStateOwner {
    private final UserRepository users;

    WatchStateOwner(UserRepository users) {
        this.users = users;
    }

    // Hold the stable account's row lock until the username-keyed operation commits.
    User forWrite(UUID accountId) {
        return users.lockByAccountId(accountId).orElseThrow(WatchStateOwner::accountGone);
    }

    String forRead(UUID accountId) {
        return users.shareLockByAccountId(accountId).map(User::getUsername).orElseThrow(WatchStateOwner::accountGone);
    }

    private static ResponseStatusException accountGone() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
}
