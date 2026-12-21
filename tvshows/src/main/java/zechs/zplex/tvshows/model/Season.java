package zechs.zplex.tvshows.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import zechs.zplex.media.model.WatchState;

public record Season(
        Integer id,
        String name,
        @JsonAlias("poster_path") String posterPath,
        @JsonAlias("release_date") String releaseDate,
        @JsonAlias("release_year") Short releaseYear,
        @JsonAlias("season_number") Short seasonNumber,
        @JsonAlias("episodes_count") Short episodeCount,
        WatchState watchState
) {
    public Season withWatchState(WatchState state) {
        return new Season(id, name, posterPath, releaseDate, releaseYear, seasonNumber, episodeCount, state);
    }
}