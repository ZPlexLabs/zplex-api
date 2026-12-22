DO $migration$
DECLARE
    fk record;
BEGIN
    SET LOCAL search_path = public, pg_catalog;
    PERFORM pg_advisory_xact_lock(209151998);
    FOR fk IN SELECT * FROM (VALUES
        ('user_blacklist', 'user_blacklist_owner_fk', 'username', 'users', 'username'),
        ('watch_progress', 'watch_progress_owner_fk', 'username', 'users', 'username'),
        ('played', 'played_owner_fk', 'username', 'users', 'username'),
        ('watchlist', 'watchlist_owner_fk', 'username', 'users', 'username'),
        ('playlist', 'playlist_owner_fk', 'username', 'users', 'username'),
        ('playlist_item', 'playlist_item_owner_fk', 'playlist_id', 'playlist', 'id')
    ) AS expected(table_name, constraint_name, column_name, target_table, target_column)
    LOOP
        IF NOT EXISTS (SELECT FROM pg_constraint
            WHERE conrelid = format('public.%I', fk.table_name)::regclass AND conname = fk.constraint_name)
        THEN
            EXECUTE format('ALTER TABLE public.%I ADD CONSTRAINT %I FOREIGN KEY (%I) REFERENCES public.%I (%I) ON DELETE CASCADE',
                fk.table_name, fk.constraint_name, fk.column_name, fk.target_table, fk.target_column);
        END IF;
        EXECUTE format('ALTER TABLE public.%I VALIDATE CONSTRAINT %I', fk.table_name, fk.constraint_name);
    END LOOP;

    IF NOT EXISTS (SELECT FROM pg_attribute
        WHERE attrelid = 'public.watch_progress'::regclass AND attname = 'resume_visible' AND NOT attisdropped)
    THEN
        ALTER TABLE watch_progress ADD COLUMN resume_visible boolean NOT NULL DEFAULT true;
        -- Initialize legacy rows only; a rerun must preserve subsequent resume decisions.
        UPDATE watch_progress AS progress
SET resume_visible = false
WHERE (progress.duration_ms > 0 AND progress.progress_ms >= progress.duration_ms - progress.duration_ms / 10)
   OR EXISTS (
    SELECT FROM played AS item
    WHERE (item.username, item.media_type, item.tmdb_id, item.season_number, item.episode_number)
        = (progress.username, progress.media_type, progress.tmdb_id, progress.season_number, progress.episode_number)
      AND item.played_at >= progress.updated_at
);
    END IF;
END;
$migration$;
