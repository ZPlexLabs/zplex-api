package zechs.zplex.userdata.model.api;

import zechs.zplex.common.model.MediaType;

import java.time.Instant;

public record WatchlistItemResponse(
        MediaType mediaType,
        Integer tmdbId,
        Instant addedAt,
        MediaSummary media
) {}
