package zechs.zplex.userdata.model.api;

import zechs.zplex.common.model.MediaType;

import java.time.Instant;

public record PlaylistItemResponse(
        Long id,
        MediaType mediaType,
        Integer tmdbId,
        int position,
        Instant addedAt,
        MediaSummary media
) {}
