package zechs.zplex.movies.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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
import zechs.zplex.filter_parser.exception.InvalidFilterException;
import zechs.zplex.filter_parser.model.Filter;
import zechs.zplex.media.model.MediaListItem;
import zechs.zplex.media.model.WatchState;
import zechs.zplex.media.model.query_filters.OrderBy;
import zechs.zplex.media.model.query_filters.SortBy;
import zechs.zplex.media.repository.CatalogWatchStateRepository;
import zechs.zplex.movies.model.LatestMovie;
import zechs.zplex.movies.model.MovieDetails;
import zechs.zplex.movies.repository.MoviesRepository;

import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

@RestController
@RequestMapping("/api/movie")
public class MovieController {

    private static final Logger LOGGER = Logger.getLogger(MovieController.class.getName());

    private final MoviesRepository moviesRepository;
    private final UserAccessService userAccessService;
    private final ParentalRatingNormalizer ratingNormalizer;
    private final CatalogWatchStateRepository watchState;

    @Autowired
    public MovieController(MoviesRepository moviesRepository, UserAccessService userAccessService,
                          ParentalRatingNormalizer ratingNormalizer, CatalogWatchStateRepository watchState) {
        this.moviesRepository = moviesRepository;
        this.userAccessService = userAccessService;
        this.ratingNormalizer = ratingNormalizer;
        this.watchState = watchState;
    }

    @GetMapping("/latest")
    @Operation(summary = "Get recently added movies")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched the requested list of recent movies.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = LatestMovie.class))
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
    public List<LatestMovie> getLatestMovies(@RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit,
                                            @AuthenticationPrincipal User user) {
        UserAccess access = userAccessService.getAccess(user);
        return access.isLibraryAllowed(Library.MOVIES.getId())
                ? moviesRepository.getLatestMovies(limit, access) : List.of();
    }

    @GetMapping("")
    @Operation(summary = "Get paginated movies with filter support.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched list of movies.",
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
    public ResponseEntity<?> getMovies(
            @RequestParam(required = false) Optional<SortBy> sortBy,
            @RequestParam(required = false) Optional<OrderBy> orderBy,
            @RequestParam(required = false) Optional<String> filterBy,
            @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(defaultValue = "1") @Min(1) int pageNumber,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false, defaultValue = "true") Boolean includeNull,
            @AuthenticationPrincipal User user
    ) {
        Filter filters = FilterExtractor.parseCatalogFilters(filterBy.orElse(""));
        if (filters.getStatus() != null) {
            throw new InvalidFilterException("Status can only filter shows.");
        }
        UserAccess access = userAccessService.getAccess(user);
        if (!access.isLibraryAllowed(Library.MOVIES.getId())) {
            return ResponseEntity.ok(new PaginatedResponse<>(List.of(), pageNumber, 0));
        }
        SortBy sort = sortBy.orElse(SortBy.TITLE);
        int pageCount = Math.ceilDiv(
                moviesRepository.countMovies(filters, sort, includeNull, access, user.getAccountId(), q), pageSize);
        if (pageCount == 0) {
            return ResponseEntity.ok(new PaginatedResponse<>(List.of(), pageNumber, 0));
        }
        if (pageNumber > pageCount) {
            return ResponseEntity.badRequest().body(new ErrorResponse("invalid_page_number",
                    String.format("Requested page %d exceeds total pages %d", pageNumber, pageCount)));
        }
        List<MediaListItem> movies = moviesRepository.getMovies(filters, sort, orderBy.orElse(OrderBy.ASC),
                pageNumber, pageSize, includeNull, access, user.getAccountId(), q);
        var states = watchState.titles(user.getAccountId(), zechs.zplex.common.model.MediaType.MOVIE,
                movies.stream().map(MediaListItem::getTmdbId).toList());
        movies.forEach(movie -> movie.setWatchState(states.getOrDefault(movie.getTmdbId(), WatchState.UNWATCHED)));
        return ResponseEntity.ok(new PaginatedResponse<>(movies, pageNumber, pageCount));
    }

    @GetMapping("/{tmdbId}")
    @Operation(summary = "Get detailed information of a movie by its ID.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched movie details.",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = MovieDetails.class)
                    )
            ),
            @ApiResponse(responseCode = "404",
                    description = "Movie not found.",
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
    public ResponseEntity<?> getMovieById(@PathVariable("tmdbId") Integer tmdbId,
                                          @AuthenticationPrincipal User user) {
        try {
            MovieDetails movie = moviesRepository.getMovieById(tmdbId);
            UserAccess access = userAccessService.getAccess(user.getUsername());
            if (!access.isLibraryAllowed(Library.MOVIES.getId())
                    || access.isBlacklisted(zechs.zplex.common.model.MediaType.MOVIE, tmdbId)
                    || !access.isRatingAllowed(ratingNormalizer.rankOf(movie.parentalRating()))) {
                LOGGER.log(Level.WARNING, "Access denied to movie id " + tmdbId + " for user " + user.getUsername());
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new ErrorResponse("Movie with id " + tmdbId + " does not exists"));
            }
            var state = watchState.titles(user.getAccountId(), zechs.zplex.common.model.MediaType.MOVIE, List.of(tmdbId))
                    .getOrDefault(tmdbId, WatchState.UNWATCHED);
            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(movie.withWatchState(state));
        } catch (EmptyResultDataAccessException e) {
            LOGGER.log(Level.WARNING, "No movie found with id " + tmdbId);
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ErrorResponse("Movie with id " + tmdbId + " does not exists"));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching movie details for id=" + tmdbId, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
    }


}
