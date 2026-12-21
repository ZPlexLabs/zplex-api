package zechs.zplex.tvshows.model;

import zechs.zplex.media.model.WatchState;

public record Episode(
        Integer id,
        String title,
        Short episodeNumber,
        Short seasonNumber,
        String overview,
        Short runtime,
        String releaseDate,
        String stillPath,
        String fileId,
        Long fileSizeBytes,
        WatchState watchState
) {
    public Episode withWatchState(WatchState state) {
        return new Episode(id, title, episodeNumber, seasonNumber, overview, runtime, releaseDate, stillPath,
                fileId, fileSizeBytes, state);
    }
}
