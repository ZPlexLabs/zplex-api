package zechs.zplex.stream.model;

import java.net.URI;
import java.time.Instant;

public record StreamGrantResponse(
        URI url,
        String grant,
        String tokenType,
        Instant expiresAt
) {}
