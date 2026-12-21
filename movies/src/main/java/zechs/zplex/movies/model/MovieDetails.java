package zechs.zplex.movies.model;

import zechs.zplex.config.model.IdNamePair;
import zechs.zplex.media.model.Cast;
import zechs.zplex.media.model.Crew;
import zechs.zplex.media.model.Studio;
import zechs.zplex.media.model.WatchState;

import java.util.List;

public record MovieDetails(
        Integer tmdbId,
        String title,
        Integer collectionId,
        String fileId,
        Long fileSizeBytes,
        String imdbId,
        Double imdbRating,
        Long imdbVotes,
        String releaseDate,
        Short releaseYear,
        String parentalRating,
        Short runtime,
        String posterPath,
        String backdropPath,
        String logoPath,
        String trailerLink,
        String tagline,
        String plot,
        String director,
        List<IdNamePair> genres,
        List<Studio> studios,
        List<Cast> casts,
        List<Crew> crews,
        List<IdNamePair> collections,
        WatchState watchState) {
    public MovieDetails withWatchState(WatchState state) {
        return new MovieDetails(tmdbId, title, collectionId, fileId, fileSizeBytes, imdbId, imdbRating,
                imdbVotes, releaseDate, releaseYear, parentalRating, runtime, posterPath, backdropPath,
                logoPath, trailerLink, tagline, plot, director, genres, studios, casts, crews, collections, state);
    }
}