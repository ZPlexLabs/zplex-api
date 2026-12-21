package zechs.zplex.userdata.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zechs.zplex.auth.model.User;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.userdata.model.Played;
import zechs.zplex.userdata.model.api.PlayedRequest;
import zechs.zplex.userdata.model.api.PlayedResponse;
import zechs.zplex.userdata.repository.PlayedRepository;
import zechs.zplex.userdata.repository.WatchProgressRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class PlayedService {

    private final PlayedRepository playedRepository;
    private final WatchProgressRepository watchProgressRepository;
    private final WatchStateOwner owner;
    private final WatchStateCatalog catalog;

    public PlayedService(PlayedRepository playedRepository, WatchProgressRepository watchProgressRepository,
                         WatchStateOwner owner, WatchStateCatalog catalog) {
        this.playedRepository = playedRepository;
        this.watchProgressRepository = watchProgressRepository;
        this.owner = owner;
        this.catalog = catalog;
    }

    public void markPlayed(UUID accountId, PlayedRequest request) {
        User user = owner.forWrite(accountId);
        catalog.requirePlayable(user, request.mediaType(), request.tmdbId(), request.seasonNumber(), request.episodeNumber());
        String username = user.getUsername();
        recordPlayed(username, request.mediaType(), request.tmdbId(), request.seasonNumberOrZero(), request.episodeNumberOrZero());
        watchProgressRepository.findByUsernameAndTmdbIdAndMediaTypeAndSeasonNumberAndEpisodeNumber(
                username, request.tmdbId(), request.mediaType(), request.seasonNumberOrZero(), request.episodeNumberOrZero())
                .ifPresent(progress -> progress.setResumeVisible(false));
    }

    void recordPlayed(String username, MediaType mediaType, Integer tmdbId, int seasonNumber, int episodeNumber) {
        boolean exists = playedRepository
                .existsByUsernameAndTmdbIdAndMediaTypeAndSeasonNumberAndEpisodeNumber(
                        username, tmdbId, mediaType, seasonNumber, episodeNumber);
        if (exists) {
            return;
        }
        Played played = new Played();
        played.setUsername(username);
        played.setMediaType(mediaType);
        played.setTmdbId(tmdbId);
        played.setSeasonNumber(seasonNumber);
        played.setEpisodeNumber(episodeNumber);
        played.setPlayedAt(Instant.now());
        playedRepository.save(played);
    }

    public void unmarkPlayed(UUID accountId, MediaType mediaType, Integer tmdbId, int seasonNumber, int episodeNumber) {
        playedRepository.deleteByUsernameAndTmdbIdAndMediaTypeAndSeasonNumberAndEpisodeNumber(
                owner.forWrite(accountId).getUsername(), tmdbId, mediaType, seasonNumber, episodeNumber);
    }

    public List<PlayedResponse> list(UUID accountId) {
        return playedRepository.findByUsernameOrderByPlayedAtDesc(owner.forRead(accountId)).stream()
                .map(PlayedResponse::from)
                .toList();
    }
}
