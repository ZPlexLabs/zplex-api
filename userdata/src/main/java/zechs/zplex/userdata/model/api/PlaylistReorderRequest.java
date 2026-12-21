package zechs.zplex.userdata.model.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record PlaylistReorderRequest(
        @NotNull(message = "itemIds is required")
        List<@NotNull @Positive Long> itemIds
) {
}
