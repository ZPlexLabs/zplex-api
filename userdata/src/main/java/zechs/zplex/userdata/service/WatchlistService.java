package zechs.zplex.userdata.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zechs.zplex.auth.model.User;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.userdata.model.WatchlistItem;
import zechs.zplex.userdata.model.api.WatchlistItemResponse;
import zechs.zplex.userdata.repository.WatchlistItemRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class WatchlistService {

    private final WatchlistItemRepository watchlistItemRepository;
    private final WatchStateOwner owner;
    private final WatchStateCatalog catalog;

    public WatchlistService(WatchlistItemRepository watchlistItemRepository, WatchStateOwner owner,
                            WatchStateCatalog catalog) {
        this.watchlistItemRepository = watchlistItemRepository;
        this.owner = owner;
        this.catalog = catalog;
    }

    public void add(UUID accountId, MediaType mediaType, Integer tmdbId) {
        User user = owner.forWrite(accountId);
        catalog.requireTitle(user, mediaType, tmdbId);
        String username = user.getUsername();
        if (watchlistItemRepository.existsByUsernameAndTmdbIdAndMediaType(username, tmdbId, mediaType)) {
            return;
        }
        WatchlistItem item = new WatchlistItem();
        item.setUsername(username);
        item.setMediaType(mediaType);
        item.setTmdbId(tmdbId);
        item.setAddedAt(Instant.now());
        watchlistItemRepository.save(item);
    }

    public void remove(UUID accountId, MediaType mediaType, Integer tmdbId) {
        watchlistItemRepository.deleteByUsernameAndTmdbIdAndMediaType(owner.forWrite(accountId).getUsername(), tmdbId, mediaType);
    }

    public List<WatchlistItemResponse> list(UUID accountId) {
        return watchlistItemRepository.findByUsernameOrderByAddedAtDesc(owner.forRead(accountId)).stream()
                .map(WatchlistItemResponse::from)
                .toList();
    }
}
