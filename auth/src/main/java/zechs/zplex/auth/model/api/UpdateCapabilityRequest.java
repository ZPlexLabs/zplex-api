package zechs.zplex.auth.model.api;

import jakarta.validation.constraints.NotNull;

import java.util.List;

public record UpdateCapabilityRequest(
        @NotNull(message = "Capabilities are required")
        List<@NotNull(message = "Capability IDs cannot be null") Integer> capabilities
) {
}