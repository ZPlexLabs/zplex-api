package zechs.zplex.movies.controller;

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

    private static final int LATEST_MOVIES_COUNT = 10;
    private final MoviesRepository moviesRepository;
    private final UserAccessService userAccessService;
    private final ParentalRatingNormalizer ratingNormalizer;

    @Autowired
    public MovieController(MoviesRepository moviesRepository, UserAccessService userAccessService,
                          ParentalRatingNormalizer ratingNormalizer) {
        this.moviesRepository = moviesRepository;
        this.userAccessService = userAccessService;
        this.ratingNormalizer = ratingNormalizer;
    }

    @GetMapping("/latest")
    @Operation(summary = "Get recently added movies")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Successfully fetched latest 10 movies.",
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
    public ResponseEntity<?> getLatestMovies(@AuthenticationPrincipal User user) {
        try {
            UserAccess access = userAccessService.getAccess(user.getUsername());
            if (!access.isLibraryAllowed(Library.MOVIES.getId())) {
                return ResponseEntity.status(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(List.of());
            }
            List<LatestMovie> latestMovies = moviesRepository.getLatestMovies(LATEST_MOVIES_COUNT, access);
            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(latestMovies);
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching latest movies", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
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
            if (!access.isLibraryAllowed(Library.MOVIES.getId())) {
                return ResponseEntity.status(HttpStatus.OK)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new PaginatedResponse<>(List.of(), pageNumberByValue, 0));
            }

            Filter filters = FilterExtractor.parseFilters(filterByValue);
            Integer count = moviesRepository.countMovies(filters, sortByValue, includeNull, access);
            int pageCount = (int) Math.ceil((double) count / pageSizeByValue);
            if (pageNumberByValue > pageCount && pageCount != 0) {
                return ResponseEntity.badRequest()
                        .body(new ErrorResponse(
                                "invalid_page_number",
                                String.format("Requested page %d exceeds total pages %d", pageNumberByValue, pageCount)
                        ));
            }

            List<MediaListItem> movies = moviesRepository.getMovies(filters, sortByValue, orderByValue, pageNumberByValue, pageSizeByValue, includeNull, access);

            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new PaginatedResponse<>(movies, pageNumberByValue, pageCount));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Exception while fetching movies", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR));
        }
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
            return ResponseEntity.status(HttpStatus.OK)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(movie);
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
