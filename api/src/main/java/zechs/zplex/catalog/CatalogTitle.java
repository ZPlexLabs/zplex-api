package zechs.zplex.catalog;

import zechs.zplex.common.model.MediaType;

public record CatalogTitle(
        MediaType mediaType, int tmdbId, String title, String posterPath, Double imdbRating, String release
) {}
