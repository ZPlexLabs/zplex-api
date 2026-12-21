package zechs.zplex.userdata.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import zechs.zplex.auth.model.User;
import zechs.zplex.userdata.model.WatchProgress;
import zechs.zplex.userdata.model.api.ContinueWatchingItem;
import zechs.zplex.userdata.model.api.ProgressUpdateRequest;
import zechs.zplex.userdata.repository.WatchProgressRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class WatchProgressService {

    private final WatchProgressRepository watchProgressRepository;
    private final PlayedService playedService;
    private final WatchStateOwner owner;
    private final WatchStateCatalog catalog;

    public WatchProgressService(WatchProgressRepository watchProgressRepository, PlayedService playedService,
                                WatchStateOwner owner, WatchStateCatalog catalog) {
        this.watchProgressRepository = watchProgressRepository;
        this.playedService = playedService;
        this.owner = owner;
        this.catalog = catalog;
    }

    public void upsertProgress(UUID accountId, ProgressUpdateRequest request) {
        long duration = request.durationMs();
        if (duration > 0 && request.progressMs() > duration) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "progressMs must not exceed the known durationMs.");
        }
        User user = owner.forWrite(accountId);
        catalog.requirePlayable(user, request.mediaType(), request.tmdbId(), request.seasonNumber(), request.episodeNumber());
        String username = user.getUsername();
        int season = request.seasonNumberOrZero();
        int episode = request.episodeNumberOrZero();
        boolean completed = duration == 0 ? Boolean.TRUE.equals(request.completed()) : request.progressMs() >= duration - duration / 10;
        WatchProgress progress = watchProgressRepository
                .findByUsernameAndTmdbIdAndMediaTypeAndSeasonNumberAndEpisodeNumber(
                        username, request.tmdbId(), request.mediaType(), season, episode)
                .orElseGet(WatchProgress::new);
        progress.setUsername(username);
        progress.setTmdbId(request.tmdbId());
        progress.setMediaType(request.mediaType());
        progress.setSeasonNumber(season);
        progress.setEpisodeNumber(episode);
        progress.setProgressMs(request.progressMs());
        progress.setDurationMs(request.durationMs());
        progress.setResumeVisible(!completed);
        progress.setUpdatedAt(Instant.now());
        watchProgressRepository.save(progress);

        if (completed) {
            playedService.recordPlayed(username, request.mediaType(), request.tmdbId(), season, episode);
        }
    }

    public List<ContinueWatchingItem> getContinueWatching(UUID accountId) {
        return watchProgressRepository.findByUsernameAndResumeVisibleTrueOrderByUpdatedAtDesc(owner.forRead(accountId)).stream()
                .map(ContinueWatchingItem::from)
                .toList();
    }

    public List<ContinueWatchingItem> getHistory(UUID accountId) {
        return watchProgressRepository.findByUsernameOrderByUpdatedAtDesc(owner.forRead(accountId)).stream()
                .map(ContinueWatchingItem::from)
                .toList();
    }

    public boolean dismiss(UUID accountId, Long id) {
        var progress = watchProgressRepository.findByIdAndUsername(id, owner.forWrite(accountId).getUsername());
        progress.ifPresent(item -> item.setResumeVisible(false));
        return progress.isPresent();
    }
}
