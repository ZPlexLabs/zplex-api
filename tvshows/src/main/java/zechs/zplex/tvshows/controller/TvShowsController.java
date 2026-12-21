package zechs.zplex.tvshows.controller;


import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.service.UserAccessService;
import zechs.zplex.common.model.ErrorResponse;
import zechs.zplex.common.model.Library;
import zechs.zplex.common.model.PaginatedResponse;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.config.service.ParentalRatingNormalizer;
import zechs.zplex.filter_parser.FilterExtractor;
import zechs.zplex.filter_parser.model.Filter;
import zechs.zplex.media.model.MediaListItem;
import zechs.zplex.media.model.query_filters.OrderBy;
import zechs.zplex.media.model.query_filters.SortBy;
import zechs.zplex.tvshows.model.Episode;
import zechs.zplex.tvshows.model.LatestTvShow;
import zechs.zplex.tvshows.model.Season;
import zechs.zplex.tvshows.model.TvShowDetails;
import zechs.zplex.tvshows.repository.TvShowsRepository;

import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

@RestController
@RequestMapping("/api/tvshows")
public class TvShowsController {

    private static final Logger LOGGER = Logger.getLogger(TvShowsController.class.getName());

    private static final int LATEST_SHOWS_COUNT = 10;
    private final TvShowsRepository tvShowsRepository;
    private final UserAccessService userAccessService;
    private final ParentalRatingNormalizer ratingNormalizer;

    @Autowired
    public TvShowsController(TvShowsRepository tvShowsRepository, UserAccessService userAccessService,
                            ParentalRatingNormalizer ratingNormalizer) {
        this.tvShowsRepository = tvShowsRepository;
        this.userAccessService = userAccessService;
        this.ratingNormalizer = ratingNormalizer;
    }

    @GetMapping("/latest")
    @Operation(summary = "Get recently added shows")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched latest 10 shows.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = LatestTvShow.class))
                    )
            ),
            @ApiResponse(responseCode = "500",
                    description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> getLatestShows(@AuthenticationPrincipal User user) {
        try {
            UserAccess access = userAccessService.getAccess(user.getUsername());
            if (!access.isLibraryAllowed(Library.SHOWS.getId())) {
                return ResponseEntity.status(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(List.of());
            }
            List<LatestTvShow> latestTvShows = tvShowsRepository.getLatestShows(LATEST_SHOWS_COUNT, access);
            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(latestTvShows);
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching latest shows", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
    }

    @GetMapping("")
    @Operation(summary = "Get paginated shows with filter support.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched list of shows.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = MediaListItem.class))
                    )
            ),
            @ApiResponse(responseCode = "500",
                    description = "Internal server error",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> getShows(
            @RequestParam(required = false) Optional<SortBy> sortBy,
            @RequestParam(required = false) Optional<OrderBy> orderBy,
            @RequestParam(required = false) Optional<String> filterBy,
            @RequestParam(required = false) Optional<Integer> pageNumber,
            @RequestParam(required = false) Optional<Integer> pageSize,
            @RequestParam(required = false, defaultValue = "true") Boolean includeNull,
            @AuthenticationPrincipal User user
    ) {
        try {
            SortBy sortByValue = sortBy.orElse(SortBy.TITLE);
            OrderBy orderByValue = orderBy.orElse(OrderBy.ASC);
            String filterByValue = filterBy.orElse("");
            Integer pageNumberByValue = pageNumber.orElse(1);
            Integer pageSizeByValue = pageSize.orElse(25);

            UserAccess access = userAccessService.getAccess(user.getUsername());
            if (!access.isLibraryAllowed(Library.SHOWS.getId())) {
                return ResponseEntity.status(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new PaginatedResponse<>(List.of(), pageNumberByValue, 0));
            }

            Filter filters = FilterExtractor.parseFilters(filterByValue);
            Integer count = tvShowsRepository.countShows(filters, sortByValue, includeNull, access);
            int pageCount = (int) Math.ceil((double) count / pageSizeByValue);
            if (pageNumberByValue > pageCount && pageCount != 0) {
                return ResponseEntity.badRequest()
                        .body(new ErrorResponse(
                                "invalid_page_number",
                                String.format("Requested page %d exceeds total pages %d", pageNumberByValue, pageCount)
                        ));
            }

            List<MediaListItem> shows = tvShowsRepository.getShows(filters, sortByValue, orderByValue, pageNumberByValue, pageSizeByValue, includeNull, access);

            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new PaginatedResponse<>(shows, pageNumberByValue, pageCount));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching shows", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
    }

    @GetMapping("/{tmdbId}")
    @Operation(summary = "Get detailed information of a TV Show by its ID.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched TV Show details.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = TvShowDetails.class)
                    )
            ),
            @ApiResponse(responseCode = "404",
                    description = "TV Show not found.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            ),
            @ApiResponse(responseCode = "500",
                    description = "Internal server error.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> getShowById(@PathVariable("tmdbId") Integer tmdbId,
                                         @AuthenticationPrincipal User user) {
        try {
            TvShowDetails show = tvShowsRepository.getShowById(tmdbId);
            UserAccess access = userAccessService.getAccess(user.getUsername());
            if (isShowHidden(tmdbId, ratingNormalizer.rankOf(show.parentalRating()), access)) {
                LOGGER.log(Level.WARNING, "Access denied to TV Show id " + tmdbId + " for user " + user.getUsername());
                return notFound(tmdbId);
            }
            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(show);
        } catch (EmptyResultDataAccessException e) {
            LOGGER.log(Level.WARNING, "No TV Show found with id " + tmdbId);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ErrorResponse("TV Show with id " + tmdbId + " does not exists"));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching TV Show details for id=" + tmdbId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
    }

    @GetMapping("/{tmdbId}/seasons")
    @Operation(summary = "Get all seasons of a TV Show by its ID.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched seasons of the TV Show.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = Season.class))
                    )
            ),
            @ApiResponse(responseCode = "404",
                    description = "TV Show or seasons not found.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            ),
            @ApiResponse(responseCode = "500",
                    description = "Internal server error.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> getSeasonsByShowId(@PathVariable("tmdbId") Integer tmdbId,
                                                @AuthenticationPrincipal User user) {
        try {
            UserAccess access = userAccessService.getAccess(user.getUsername());
            if (isShowHidden(tmdbId, ratingNormalizer.rankOf(tvShowsRepository.getShowRating(tmdbId)), access)) {
                LOGGER.log(Level.WARNING, "Access denied to TV Show id " + tmdbId + " for user " + user.getUsername());
                return notFound(tmdbId);
            }
            List<Season> seasons = tvShowsRepository.getSeasonsByShowId(tmdbId);
            if (seasons == null || seasons.isEmpty()) {
                LOGGER.log(Level.WARNING, "No seasons found for TV Show with id " + tmdbId);
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new ErrorResponse("No seasons found for TV Show with id " + tmdbId));
            }
            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(seasons);
        } catch (EmptyResultDataAccessException e) {
            LOGGER.log(Level.WARNING, "No TV Show found with id " + tmdbId);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ErrorResponse("TV Show with id " + tmdbId + " does not exist"));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching seasons for TV Show id=" + tmdbId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
    }

    @GetMapping("/{tmdbId}/seasons/{seasonId}")
    @Operation(summary = "Get all episodes of a season by its ID.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched episodes for the season.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = Episode.class))
                    )
            ),
            @ApiResponse(responseCode = "404",
                    description = "Season or episodes not found.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            ),
            @ApiResponse(responseCode = "500",
                    description = "Internal server error.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    public ResponseEntity<?> getEpisodesBySeasonId(@PathVariable("tmdbId") Integer tmdbId,
                                                   @PathVariable("seasonId") Integer seasonId,
                                                   @AuthenticationPrincipal User user) {
        try {
            UserAccess access = userAccessService.getAccess(user.getUsername());
            if (isShowHidden(tmdbId, ratingNormalizer.rankOf(tvShowsRepository.getShowRating(tmdbId)), access)) {
                LOGGER.log(Level.WARNING, "Access denied to TV Show id " + tmdbId + " for user " + user.getUsername());
                return notFound(tmdbId);
            }
            List<Episode> episodes = tvShowsRepository.getEpisodesBySeasonId(tmdbId, seasonId);
            if (episodes == null || episodes.isEmpty()) {
                LOGGER.log(Level.WARNING, "No episodes found for Season with id " + seasonId);
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new ErrorResponse("No episodes found for Season with id " + seasonId));
            }
            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(episodes);
        } catch (EmptyResultDataAccessException e) {
            LOGGER.log(Level.WARNING, "No Season found with id " + seasonId);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ErrorResponse("Season with id " + seasonId + " does not exist"));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching episodes for Season id=" + seasonId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
    }

    private boolean isShowHidden(Integer tmdbId, Integer ratingRank, UserAccess access) {
        return !access.isLibraryAllowed(Library.SHOWS.getId())
                || access.isBlacklisted(zechs.zplex.common.model.MediaType.SHOW, tmdbId)
                || !access.isRatingAllowed(ratingRank);
    }

    private ResponseEntity<?> notFound(Integer tmdbId) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse("TV Show with id " + tmdbId + " does not exists"));
    }


}
