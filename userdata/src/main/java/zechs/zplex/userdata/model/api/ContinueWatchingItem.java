package zechs.zplex.userdata.model.api;

import zechs.zplex.common.model.MediaType;

import java.time.Instant;

public record ContinueWatchingItem(
        Long id,
        MediaType mediaType,
        Integer tmdbId,
        int seasonNumber,
        int episodeNumber,
        long progressMs,
        long durationMs,
        Instant updatedAt,
        MediaSummary media
) {}
