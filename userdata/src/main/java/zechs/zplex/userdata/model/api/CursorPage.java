package zechs.zplex.userdata.model.api;

import java.util.List;

public record CursorPage<T>(List<T> data, String nextCursor) {
    public static final String DEFAULT_LIMIT = "25";
    public static final int MAX_LIMIT = 100;
}
