package zechs.zplex.userdata.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zechs.zplex.auth.model.User;
import zechs.zplex.common.model.ErrorResponse;
import zechs.zplex.userdata.model.api.CursorPage;
import zechs.zplex.userdata.model.api.PlaylistDetailResponse;
import zechs.zplex.userdata.model.api.PlaylistItemRequest;
import zechs.zplex.userdata.model.api.PlaylistNameRequest;
import zechs.zplex.userdata.model.api.PlaylistReorderRequest;
import zechs.zplex.userdata.model.api.PlaylistResponse;
import zechs.zplex.userdata.service.PlaylistService;
import zechs.zplex.userdata.service.UserDataReadService;

@RestController
@RequestMapping("/api/me/playlists")
public class PlaylistController {

    private final PlaylistService playlistService;
    private final UserDataReadService reads;

    public PlaylistController(PlaylistService playlistService, UserDataReadService reads) {
        this.playlistService = playlistService;
        this.reads = reads;
    }

    @GetMapping
    @Operation(summary = "List the authenticated user's playlists")
    public CursorPage<PlaylistResponse> list(
            @RequestParam(defaultValue = CursorPage.DEFAULT_LIMIT) @Min(1) @Max(CursorPage.MAX_LIMIT) int limit,
            @RequestParam(required = false) String cursor, @AuthenticationPrincipal User user) {
        return reads.playlists(user.getAccountId(), limit, cursor);
    }

    @PostMapping
    @Operation(summary = "Create a playlist for the authenticated user")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Created",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PlaylistResponse.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Invalid payload"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> create(@Valid @RequestBody PlaylistNameRequest request,
                                    @AuthenticationPrincipal User user) {
        PlaylistResponse created = playlistService.create(user.getAccountId(), request.name());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{playlistId}")
    @Operation(summary = "Get a playlist with its ordered items")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Playlist",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PlaylistDetailResponse.class)
                    )
            ),
            @ApiResponse(responseCode = "404", description = "No matching playlist for this user"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> get(@PathVariable Long playlistId,
                                 @RequestParam(defaultValue = CursorPage.DEFAULT_LIMIT) @Min(1) @Max(CursorPage.MAX_LIMIT) int limit,
                                 @RequestParam(required = false) String cursor, @AuthenticationPrincipal User user) {
        return reads.playlist(user.getAccountId(), playlistId, limit, cursor)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> toStatus(false));
    }

    @PutMapping("/{playlistId}")
    @Operation(summary = "Rename a playlist")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Renamed"),
            @ApiResponse(responseCode = "400", description = "Invalid payload"),
            @ApiResponse(responseCode = "404", description = "No matching playlist for this user"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> rename(@PathVariable Long playlistId,
                                    @Valid @RequestBody PlaylistNameRequest request,
                                    @AuthenticationPrincipal User user) {
        return toStatus(playlistService.rename(user.getAccountId(), playlistId, request.name()));
    }

    @DeleteMapping("/{playlistId}")
    @Operation(summary = "Delete a playlist and its items")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Deleted"),
            @ApiResponse(responseCode = "404", description = "No matching playlist for this user"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> delete(@PathVariable Long playlistId,
                                    @AuthenticationPrincipal User user) {
        return toStatus(playlistService.delete(user.getAccountId(), playlistId));
    }

    @PostMapping("/{playlistId}/items")
    @Operation(summary = "Append a title to a playlist")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Added"),
            @ApiResponse(responseCode = "400", description = "Invalid payload"),
            @ApiResponse(responseCode = "404", description = "No matching playlist for this user"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> addItem(@PathVariable Long playlistId,
                                     @Valid @RequestBody PlaylistItemRequest request,
                                     @AuthenticationPrincipal User user) {
        return toStatus(playlistService.addItem(
                user.getAccountId(), playlistId, request.mediaType(), request.tmdbId()));
    }

    @DeleteMapping("/{playlistId}/items/{itemId}")
    @Operation(summary = "Remove a title from a playlist")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Removed"),
            @ApiResponse(responseCode = "404", description = "No matching playlist/item for this user"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> removeItem(@PathVariable Long playlistId,
                                        @PathVariable Long itemId,
                                        @AuthenticationPrincipal User user) {
        return toStatus(playlistService.removeItem(user.getAccountId(), playlistId, itemId));
    }

    @PutMapping("/{playlistId}/items/order")
    @Operation(summary = "Reorder a playlist's items")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Reordered"),
            @ApiResponse(responseCode = "400", description = "Invalid payload"),
            @ApiResponse(responseCode = "404", description = "No matching playlist for this user"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> reorder(@PathVariable Long playlistId,
                                     @Valid @RequestBody PlaylistReorderRequest request,
                                     @AuthenticationPrincipal User user) {
        return toStatus(playlistService.reorder(user.getAccountId(), playlistId, request.itemIds()));
    }

    private ResponseEntity<?> toStatus(boolean found) {
        return found ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.NOT_FOUND).body(ErrorResponse.of(HttpStatus.NOT_FOUND));
    }
}
