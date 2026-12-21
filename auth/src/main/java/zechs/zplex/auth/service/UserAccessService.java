package zechs.zplex.auth.service;

import org.springframework.stereotype.Service;
import zechs.zplex.auth.exception.UserDoesNotExist;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.model.UserBlacklist;
import zechs.zplex.auth.repository.UserBlacklistRepository;
import zechs.zplex.auth.repository.UserRepository;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.UserAccess;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

@Service
public class UserAccessService {

    private final UserRepository userRepository;
    private final UserBlacklistRepository userBlacklistRepository;

    public UserAccessService(UserRepository userRepository, UserBlacklistRepository userBlacklistRepository) {
        this.userRepository = userRepository;
        this.userBlacklistRepository = userBlacklistRepository;
    }

    public UserAccess getAccess(String username) throws UserDoesNotExist {
        return getAccess(userRepository.findByUsername(username)
                .orElseThrow(() -> new UserDoesNotExist(username)));
    }

    public UserAccess getAccess(User user) {
        Map<MediaType, Set<Integer>> blacklist = new EnumMap<>(MediaType.class);
        for (UserBlacklist entry : userBlacklistRepository.findByIdUsername(user.getUsername())) {
            blacklist.computeIfAbsent(entry.getId().getMediaType(), key -> new HashSet<>())
                    .add(entry.getId().getTmdbId());
        }

        return new UserAccess(user.getAllowedLibraries(), user.getMaxRatingRank(),
                user.isAllowUnrated(), blacklist);
    }
}
