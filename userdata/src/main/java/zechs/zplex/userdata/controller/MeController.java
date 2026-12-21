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
import zechs.zplex.userdata.model.api.ContinueWatchingItem;
import zechs.zplex.userdata.model.api.CursorPage;
import zechs.zplex.userdata.model.api.PlayedRequest;
import zechs.zplex.userdata.model.api.PlayedResponse;
import zechs.zplex.userdata.model.api.ProgressUpdateRequest;
import zechs.zplex.userdata.model.api.WatchlistItemResponse;
import zechs.zplex.userdata.model.api.WatchlistRequest;
import zechs.zplex.userdata.service.PlayedService;
import zechs.zplex.userdata.service.UserDataReadService;
import zechs.zplex.userdata.service.WatchProgressService;
import zechs.zplex.userdata.service.WatchlistService;

@RestController
@RequestMapping("/api/me")
public class MeController {

    private final WatchProgressService watchProgressService;
    private final WatchlistService watchlistService;
    private final PlayedService playedService;
    private final UserDataReadService reads;

    public MeController(WatchProgressService watchProgressService,
                       WatchlistService watchlistService,
                       PlayedService playedService, UserDataReadService reads) {
        this.watchProgressService = watchProgressService;
        this.watchlistService = watchlistService;
        this.playedService = playedService;
        this.reads = reads;
    }

    @PutMapping("/progress")
    @Operation(summary = "Upsert watch progress for the authenticated user")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Progress saved"),
            @ApiResponse(responseCode = "400", description = "Invalid progress payload"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> updateProgress(@Valid @RequestBody ProgressUpdateRequest request,
                                            @AuthenticationPrincipal User user) {
        watchProgressService.upsertProgress(user.getAccountId(), request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/continue-watching")
    @Operation(summary = "List in-progress titles for the authenticated user")
    public CursorPage<ContinueWatchingItem> continueWatching(
            @RequestParam(defaultValue = CursorPage.DEFAULT_LIMIT) @Min(1) @Max(CursorPage.MAX_LIMIT) int limit,
            @RequestParam(required = false) String cursor, @AuthenticationPrincipal User user) {
        return reads.progress(user.getAccountId(), true, limit, cursor);
    }

    @GetMapping("/history")
    @Operation(summary = "Get a page of the authenticated user's watch history")
    public CursorPage<ContinueWatchingItem> history(
            @RequestParam(defaultValue = CursorPage.DEFAULT_LIMIT) @Min(1) @Max(CursorPage.MAX_LIMIT) int limit,
            @RequestParam(required = false) String cursor, @AuthenticationPrincipal User user) {
        return reads.progress(user.getAccountId(), false, limit, cursor);
    }

    @DeleteMapping("/continue-watching/{id}")
    @Operation(summary = "Dismiss a resumed title from the authenticated user's continue-watching")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Dismissed"),
            @ApiResponse(responseCode = "404", description = "No matching item for this user"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> dismissContinueWatching(@PathVariable Long id,
                                                     @AuthenticationPrincipal User user) {
        return watchProgressService.dismiss(user.getAccountId(), id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.NOT_FOUND).body(ErrorResponse.of(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/watchlist")
    @Operation(summary = "List the authenticated user's watchlist")
    public CursorPage<WatchlistItemResponse> watchlist(
            @RequestParam(defaultValue = CursorPage.DEFAULT_LIMIT) @Min(1) @Max(CursorPage.MAX_LIMIT) int limit,
            @RequestParam(required = false) String cursor, @AuthenticationPrincipal User user) {
        return reads.watchlist(user.getAccountId(), limit, cursor);
    }

    @PostMapping("/watchlist")
    @Operation(summary = "Add a title to the authenticated user's watchlist")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Added to watchlist"),
            @ApiResponse(responseCode = "400", description = "Invalid payload"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> addToWatchlist(@Valid @RequestBody WatchlistRequest request,
                                            @AuthenticationPrincipal User user) {
        watchlistService.add(user.getAccountId(), request.mediaType(), request.tmdbId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/watchlist/{mediaType}/{tmdbId}")
    @Operation(summary = "Remove a title from the authenticated user's watchlist")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Removed from watchlist"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> removeFromWatchlist(@PathVariable zechs.zplex.common.model.MediaType mediaType,
                                                 @PathVariable Integer tmdbId,
                                                 @AuthenticationPrincipal User user) {
        watchlistService.remove(user.getAccountId(), mediaType, tmdbId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/played")
    @Operation(summary = "List titles the authenticated user has marked as played")
    public CursorPage<PlayedResponse> played(
            @RequestParam(defaultValue = CursorPage.DEFAULT_LIMIT) @Min(1) @Max(CursorPage.MAX_LIMIT) int limit,
            @RequestParam(required = false) String cursor, @AuthenticationPrincipal User user) {
        return reads.played(user.getAccountId(), limit, cursor);
    }

    @PostMapping("/played")
    @Operation(summary = "Mark a title as played for the authenticated user")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Marked as played"),
            @ApiResponse(responseCode = "400", description = "Invalid payload"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> markPlayed(@Valid @RequestBody PlayedRequest request,
                                        @AuthenticationPrincipal User user) {
        playedService.markPlayed(user.getAccountId(), request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/played/{mediaType}/{tmdbId}")
    @Operation(summary = "Unmark a title as played for the authenticated user")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Unmarked as played"),
            @ApiResponse(responseCode = "500", description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> unmarkPlayed(@PathVariable zechs.zplex.common.model.MediaType mediaType,
                                          @PathVariable Integer tmdbId,
                                          @RequestParam(defaultValue = "0") int seasonNumber,
                                          @RequestParam(defaultValue = "0") int episodeNumber,
                                          @AuthenticationPrincipal User user) {
        playedService.unmarkPlayed(user.getAccountId(), mediaType, tmdbId, seasonNumber, episodeNumber);
        return ResponseEntity.noContent().build();
    }
}
