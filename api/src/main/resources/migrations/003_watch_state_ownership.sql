ALTER TABLE user_blacklist ADD CONSTRAINT user_blacklist_owner_fk
    FOREIGN KEY (username) REFERENCES users (username) ON DELETE CASCADE;
ALTER TABLE watch_progress ADD CONSTRAINT watch_progress_owner_fk
    FOREIGN KEY (username) REFERENCES users (username) ON DELETE CASCADE;
ALTER TABLE played ADD CONSTRAINT played_owner_fk
    FOREIGN KEY (username) REFERENCES users (username) ON DELETE CASCADE;
ALTER TABLE watchlist ADD CONSTRAINT watchlist_owner_fk
    FOREIGN KEY (username) REFERENCES users (username) ON DELETE CASCADE;
ALTER TABLE playlist ADD CONSTRAINT playlist_owner_fk
    FOREIGN KEY (username) REFERENCES users (username) ON DELETE CASCADE;
ALTER TABLE playlist_item ADD CONSTRAINT playlist_item_owner_fk
    FOREIGN KEY (playlist_id) REFERENCES playlist (id) ON DELETE CASCADE;

ALTER TABLE watch_progress ADD COLUMN resume_visible boolean NOT NULL DEFAULT true;

UPDATE watch_progress AS progress
SET resume_visible = false
WHERE (progress.duration_ms > 0 AND progress.progress_ms >= progress.duration_ms - progress.duration_ms / 10)
   OR EXISTS (
    SELECT FROM played AS item
    WHERE (item.username, item.media_type, item.tmdb_id, item.season_number, item.episode_number)
        = (progress.username, progress.media_type, progress.tmdb_id, progress.season_number, progress.episode_number)
      AND item.played_at >= progress.updated_at
);
