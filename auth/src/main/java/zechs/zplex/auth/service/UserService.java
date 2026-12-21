package zechs.zplex.auth.service;


import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zechs.zplex.auth.exception.*;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.model.UserBlacklist;
import zechs.zplex.auth.model.UserBlacklistId;
import zechs.zplex.auth.model.api.BlacklistEntry;
import zechs.zplex.auth.model.api.SignupRequest;
import zechs.zplex.auth.model.api.UserSummaryResponse;
import zechs.zplex.auth.repository.UserBlacklistRepository;
import zechs.zplex.auth.repository.UserRepository;
import zechs.zplex.auth.utils.PasswordUtil;
import zechs.zplex.common.capability.Capabilities;
import zechs.zplex.common.capability.Capability;
import zechs.zplex.common.model.Library;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.PaginatedResponse;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

@Service
public class UserService {

    private static final Logger logger = Logger.getLogger(UserService.class.getName());
    private final UserRepository userRepository;
    private final UserBlacklistRepository userBlacklistRepository;
    private final TokenService tokenService;
    private final JdbcClient jdbc;

    public UserService(UserRepository userRepository, UserBlacklistRepository userBlacklistRepository,
                       TokenService tokenService, JdbcClient jdbc) {
        this.userRepository = userRepository;
        this.userBlacklistRepository = userBlacklistRepository;
        this.tokenService = tokenService;
        this.jdbc = jdbc;
    }

    @Transactional
    public void createAdminUser(String envAdminPassword) {
        if (userRepository.existsByUsername("admin")) {
            return;
        }
        if (!PasswordUtil.isValidNewPassword(envAdminPassword)) {
            throw new IllegalStateException("Initial ADMIN_PASSWORD must be at least 8 characters and at most 72 UTF-8 bytes.");
        }

        User admin = new User();
        admin.setUsername("admin");
        admin.setFirstName("Administrator");
        admin.setLastName("");
        admin.setPassword(PasswordUtil.encode(envAdminPassword));
        admin.setCapabilities(Capabilities.getAllCapabilities().stream().mapToInt(Capability::getId).toArray());
        admin.setAdult(true);
        admin.setAllowedLibraries(Library.getAllIds());
        admin.setMaxRatingRank(Integer.MAX_VALUE);
        admin.setAllowUnrated(true);
        userRepository.save(admin);
        logger.info("Created initial admin account.");
    }

    private User lockUser(String username) {
        return userRepository.lockByUsername(username).orElseThrow(() -> new UserDoesNotExist(username));
    }

    @Transactional
    public PasswordChange changePassword(UUID accountId, UUID sessionId, String currentPassword, String newPassword) {
        if (userRepository.lockByAccountId(accountId).isEmpty()) {
            return PasswordChange.INVALID_SESSION;
        }
        var current = userRepository.findActiveSessionUser(accountId, sessionId);
        if (current.isEmpty()) {
            return PasswordChange.INVALID_SESSION;
        }
        User user = current.get();
        if (!PasswordUtil.matches(currentPassword, user.getPassword())) {
            logger.fine("Password change rejected");
            return PasswordChange.INCORRECT_PASSWORD;
        }
        setPassword(user, newPassword);
        return PasswordChange.CHANGED;
    }

    @Transactional
    public void resetPassword(String username, String newPassword) {
        setPassword(lockUser(username), newPassword);
        logger.log(Level.INFO, "Reset password for user: " + username);
    }

    private void setPassword(User user, String newPassword) {
        user.setPassword(PasswordUtil.encode(newPassword));
        tokenService.revokeAll(user.getAccountId());
    }

    public enum PasswordChange {
        CHANGED, INVALID_SESSION, INCORRECT_PASSWORD
    }

    @Transactional
    public void createNewUser(SignupRequest signupRequest) throws UsernameConflict {
        try {
            if (userRepository.existsByUsername(signupRequest.username())) {
                logger.log(Level.INFO, "User " + signupRequest.username() + " already exists.");
                throw new UsernameConflict(signupRequest.username());
            }

            User newUser = new User();
            newUser.setUsername(signupRequest.username());
            newUser.setFirstName(signupRequest.firstName());
            newUser.setLastName(signupRequest.lastName());
            newUser.setPassword(PasswordUtil.encode(signupRequest.password()));
            newUser.setCapabilities(new int[]{});
            newUser.setAdult(false);
            newUser.setAllowedLibraries(new int[]{}); // no library access until admin grants
            newUser.setMaxRatingRank(0);
            newUser.setAllowUnrated(false);

            userRepository.save(newUser);
            logger.log(Level.INFO, "User " + signupRequest.username() + " created.");
        } catch (UsernameConflict conflict) {
            throw conflict;
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to create user " + signupRequest.username() + ": " + e.getMessage(), e);
            throw new UserNotCreated("User not created: " + e.getMessage());
        }
    }

    @Transactional
    public void updateUserCapabilities(String username, int[] capabilities)
            throws UserDoesNotExist, UnknownCapability {
        validateCapabilities(capabilities);
        User user = lockUser(username);
        if (!java.util.Arrays.equals(user.getCapabilities(), capabilities)) {
            user.setCapabilities(capabilities);
            tokenService.revokeAll(user.getAccountId());
            logger.log(Level.INFO, "Updated capabilities for user: " + username);
        }
    }

    private void validateCapabilities(int[] capabilities) throws UnknownCapability {
        Set<Integer> seen = new java.util.HashSet<>();
        for (int capability : capabilities) {
            if (Capabilities.getById(capability) == null || !seen.add(capability)) {
                throw new UnknownCapability(String.valueOf(capability));
            }
        }
    }

    @Transactional
    public void deleteUser(String username) throws UserDoesNotExist {
        User user = lockUser(username);
        jdbc.sql("DELETE FROM refresh_tokens WHERE user_id = ?").param(user.getUsername()).update();
        userRepository.delete(user);
        logger.log(Level.INFO, "Deleted user: " + username);
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<UserSummaryResponse> listUsers(int pageNumber, int pageSize) {
        int pageCount = Math.toIntExact(Math.ceilDiv(userRepository.count(), pageSize));
        if (pageNumber > pageCount) {
            return new PaginatedResponse<>(List.of(), pageNumber, pageCount);
        }
        var users = userRepository.findByOrderByUsernameAsc(PageRequest.of(pageNumber - 1, pageSize));
        if (users.isEmpty()) {
            return new PaginatedResponse<>(List.of(), pageNumber, pageCount);
        }
        var usernames = users.stream().map(User::getUsername).toList();
        var blacklists = userBlacklistRepository.findByIdUsernameInOrderByIdMediaTypeAscIdTmdbIdAsc(usernames)
                .stream().collect(Collectors.groupingBy(entry -> entry.getId().getUsername(),
                        Collectors.mapping(UserService::blacklistEntry, Collectors.toList())));
        var summaries = users.stream()
                .map(user -> summarize(user, blacklists.getOrDefault(user.getUsername(), List.of())))
                .toList();
        return new PaginatedResponse<>(summaries, pageNumber, pageCount);
    }

    public UserSummaryResponse getProfile(User user) {
        List<BlacklistEntry> blacklist = userBlacklistRepository.findByIdUsername(user.getUsername()).stream()
                .map(UserService::blacklistEntry).toList();
        return summarize(user, blacklist);
    }

    private static BlacklistEntry blacklistEntry(UserBlacklist entry) {
        return new BlacklistEntry(entry.getId().getMediaType(), entry.getId().getTmdbId());
    }

    private static UserSummaryResponse summarize(User user, List<BlacklistEntry> blacklist) {
        return new UserSummaryResponse(
                user.getUsername(), user.getFirstName(), user.getLastName(),
                user.getCapabilities(), user.getAdult(), user.getAllowedLibraries(),
                user.getMaxRatingRank(), user.isAllowUnrated(), blacklist);
    }

    @Transactional
    public void updateUserAccess(String username, int[] allowedLibraries, int maxRatingRank, boolean allowUnrated)
            throws UserDoesNotExist, InvalidAccessRequest {
        validateLibraries(allowedLibraries);
        User user = lockUser(username);
        user.setAllowedLibraries(allowedLibraries);
        user.setMaxRatingRank(maxRatingRank);
        user.setAllowUnrated(allowUnrated);
        tokenService.revokeAll(user.getAccountId());
        logger.log(Level.INFO, "Updated access for user: " + username);
    }

    private void validateLibraries(int[] allowedLibraries) throws InvalidAccessRequest {
        for (int id : allowedLibraries) {
            if (Library.getById(id) == null) {
                throw new InvalidAccessRequest("Unknown library id: " + id);
            }
        }
    }

    @Transactional
    public void addToBlacklist(String username, MediaType mediaType, int tmdbId) throws UserDoesNotExist {
        User user = lockUser(username);
        userBlacklistRepository.save(new UserBlacklist(username, mediaType, tmdbId));
        tokenService.revokeAll(user.getAccountId());
        logger.log(Level.INFO, "Blacklisted " + mediaType + " " + tmdbId + " for user: " + username);
    }

    @Transactional
    public void removeFromBlacklist(String username, MediaType mediaType, int tmdbId) throws UserDoesNotExist {
        User user = lockUser(username);
        userBlacklistRepository.deleteById(new UserBlacklistId(username, mediaType, tmdbId));
        tokenService.revokeAll(user.getAccountId());
        logger.log(Level.INFO, "Removed blacklist " + mediaType + " " + tmdbId + " for user: " + username);
    }
}
