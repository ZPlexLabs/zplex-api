package zechs.zplex.userdata.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.userdata.model.Played;

public interface PlayedRepository extends JpaRepository<Played, Long> {

    boolean existsByUsernameAndTmdbIdAndMediaTypeAndSeasonNumberAndEpisodeNumber(
            String username, Integer tmdbId, MediaType mediaType, int seasonNumber, int episodeNumber);

    void deleteByUsernameAndTmdbIdAndMediaTypeAndSeasonNumberAndEpisodeNumber(
            String username, Integer tmdbId, MediaType mediaType, int seasonNumber, int episodeNumber);
}
