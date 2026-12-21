package zechs.zplex.media.model;

public record NextEpisode(int episodeId, int seasonId, int seasonNumber, int episodeNumber, String title,
                          WatchState watchState) {}
