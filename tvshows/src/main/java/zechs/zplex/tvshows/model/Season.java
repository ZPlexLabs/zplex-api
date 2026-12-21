package zechs.zplex.tvshows.model;

import com.fasterxml.jackson.annotation.JsonAlias;

public record Season(
        Integer id,
        String name,
        @JsonAlias("poster_path") String posterPath,
        @JsonAlias("release_date") String releaseDate,
        @JsonAlias("release_year") Short releaseYear,
        @JsonAlias("season_number") Short seasonNumber,
        @JsonAlias("episodes_count") Short episodeCount
) {
}