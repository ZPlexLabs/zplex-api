package zechs.zplex.userdata.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.userdata.model.Playlist;
import zechs.zplex.userdata.model.PlaylistItem;
import zechs.zplex.userdata.model.api.PlaylistDetailResponse;
import zechs.zplex.userdata.model.api.PlaylistItemResponse;
import zechs.zplex.userdata.model.api.PlaylistResponse;
import zechs.zplex.userdata.repository.PlaylistItemRepository;
import zechs.zplex.userdata.repository.PlaylistRepository;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

@Service
@Transactional
public class PlaylistService {

    private final PlaylistRepository playlistRepository;
    private final PlaylistItemRepository playlistItemRepository;
    private final WatchStateOwner owner;

    public PlaylistService(PlaylistRepository playlistRepository,
                           PlaylistItemRepository playlistItemRepository, WatchStateOwner owner) {
        this.playlistRepository = playlistRepository;
        this.playlistItemRepository = playlistItemRepository;
        this.owner = owner;
    }

    public PlaylistResponse create(UUID accountId, String name) {
        Instant now = Instant.now();
        Playlist playlist = new Playlist();
        playlist.setUsername(owner.forWrite(accountId).getUsername());
        playlist.setName(name);
        playlist.setCreatedAt(now);
        playlist.setUpdatedAt(now);
        return PlaylistResponse.from(playlistRepository.save(playlist));
    }

    public List<PlaylistResponse> list(UUID accountId) {
        return playlistRepository.findByUsernameOrderByUpdatedAtDesc(owner.forRead(accountId)).stream()
                .map(PlaylistResponse::from)
                .toList();
    }

    public Optional<PlaylistDetailResponse> get(UUID accountId, Long playlistId) {
        return playlistRepository.findByIdAndUsername(playlistId, owner.forRead(accountId))
                .map(playlist -> PlaylistDetailResponse.from(playlist, itemsOf(playlistId)));
    }

    public boolean rename(UUID accountId, Long playlistId, String name) {
        Optional<Playlist> found = lockPlaylist(accountId, playlistId);
        if (found.isEmpty()) {
            return false;
        }
        Playlist playlist = found.get();
        playlist.setName(name);
        playlist.setUpdatedAt(Instant.now());
        playlistRepository.save(playlist);
        return true;
    }

    public boolean delete(UUID accountId, Long playlistId) {
        Optional<Playlist> found = lockPlaylist(accountId, playlistId);
        if (found.isEmpty()) {
            return false;
        }
        playlistRepository.delete(found.get());
        return true;
    }

    public boolean addItem(UUID accountId, Long playlistId, MediaType mediaType, Integer tmdbId) {
        Optional<Playlist> found = lockPlaylist(accountId, playlistId);
        if (found.isEmpty()) {
            return false;
        }
        if (playlistItemRepository.existsByPlaylistIdAndTmdbIdAndMediaType(playlistId, tmdbId, mediaType)) {
            return true;
        }
        PlaylistItem last = playlistItemRepository.findFirstByPlaylistIdOrderByPositionDesc(playlistId);
        int nextPosition = last == null ? 0 : last.getPosition() + 1;
        PlaylistItem item = new PlaylistItem();
        item.setPlaylistId(playlistId);
        item.setMediaType(mediaType);
        item.setTmdbId(tmdbId);
        item.setPosition(nextPosition);
        item.setAddedAt(Instant.now());
        playlistItemRepository.save(item);
        touch(found.get());
        return true;
    }

    public boolean removeItem(UUID accountId, Long playlistId, Long itemId) {
        Optional<Playlist> found = lockPlaylist(accountId, playlistId);
        if (found.isEmpty()) {
            return false;
        }
        boolean removed = playlistItemRepository.deleteByIdAndPlaylistId(itemId, playlistId) > 0;
        if (removed) {
            touch(found.get());
        }
        return removed;
    }

    public boolean reorder(UUID accountId, Long playlistId, List<Long> itemIds) {
        Optional<Playlist> found = lockPlaylist(accountId, playlistId);
        if (found.isEmpty()) {
            return false;
        }
        Map<Long, PlaylistItem> byId = playlistItemRepository.findByPlaylistIdOrderByPositionAsc(playlistId).stream()
                .collect(java.util.stream.Collectors.toMap(PlaylistItem::getId, Function.identity()));
        if (itemIds.size() != byId.size() || !new HashSet<>(itemIds).equals(byId.keySet())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "List each playlist item exactly once.");
        }
        for (int position = 0; position < itemIds.size(); position++) {
            byId.get(itemIds.get(position)).setPosition(position);
        }
        touch(found.get());
        return true;
    }

    private Optional<Playlist> lockPlaylist(UUID accountId, Long playlistId) {
        return playlistRepository.findByIdAndUsername(playlistId, owner.forWrite(accountId).getUsername());
    }

    private List<PlaylistItemResponse> itemsOf(Long playlistId) {
        return playlistItemRepository.findByPlaylistIdOrderByPositionAsc(playlistId).stream()
                .map(PlaylistItemResponse::from)
                .toList();
    }

    private void touch(Playlist playlist) {
        playlist.setUpdatedAt(Instant.now());
        playlistRepository.save(playlist);
    }
}
