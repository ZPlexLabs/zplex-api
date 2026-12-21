package zechs.zplex.userdata.model.api;

import zechs.zplex.common.model.MediaType;

import java.time.Instant;

public record PlayedResponse(
        MediaType mediaType,
        Integer tmdbId,
        int seasonNumber,
        int episodeNumber,
        Instant playedAt,
        MediaSummary media
) {}
