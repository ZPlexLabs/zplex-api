package zechs.zplex.media.model;

import java.time.Instant;

public record WatchState(boolean played, Progress progress) {
    public static final WatchState UNWATCHED = new WatchState(false, null);

    public record Progress(int seasonNumber, int episodeNumber, long progressMs, long durationMs,
                           Instant updatedAt, boolean resumeVisible) {}
}
