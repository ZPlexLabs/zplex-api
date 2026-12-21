package zechs.zplex.stream.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.annotation.CurrentSecurityContext;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.utils.JwtUtil.GrantType;
import zechs.zplex.common.model.ErrorResponse;
import zechs.zplex.stream.model.StreamGrantResponse;
import zechs.zplex.stream.service.StreamGrantService;

import java.util.UUID;
import java.util.logging.Logger;

@RestController
public class StreamGrantController {

    private static final Logger logger = Logger.getLogger(StreamGrantController.class.getName());
    private final StreamGrantService streamGrantService;

    public StreamGrantController(StreamGrantService streamGrantService) {
        this.streamGrantService = streamGrantService;
    }

    @GetMapping("/api/stream/grant/{fileId}")
    @Operation(summary = "Create a short-lived stream grant for an accessible file")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Stream grant created"),
            @ApiResponse(responseCode = "401", description = "Active API session required"),
            @ApiResponse(responseCode = "403", description = "Streaming is not allowed"),
            @ApiResponse(responseCode = "404", description = "File not found")
    })
    public ResponseEntity<StreamGrantResponse> createStreamGrant(
            @PathVariable String fileId, @AuthenticationPrincipal User user,
            @CurrentSecurityContext(expression = "authentication.details") UUID sessionId) {
        return createGrant(user, sessionId, fileId, GrantType.STREAM);
    }

    @GetMapping("/api/download/grant/{fileId}")
    @Operation(summary = "Create a short-lived offline download grant for an accessible file")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Download grant created"),
            @ApiResponse(responseCode = "401", description = "Active API session required"),
            @ApiResponse(responseCode = "403", description = "Streaming and downloading capabilities required"),
            @ApiResponse(responseCode = "404", description = "File not found")
    })
    public ResponseEntity<StreamGrantResponse> createDownloadGrant(
            @PathVariable String fileId, @AuthenticationPrincipal User user,
            @CurrentSecurityContext(expression = "authentication.details") UUID sessionId) {
        return createGrant(user, sessionId, fileId, GrantType.DOWNLOAD);
    }

    private ResponseEntity<StreamGrantResponse> createGrant(User user, UUID sessionId, String fileId, GrantType type) {
        StreamGrantResponse response = streamGrantService.createGrant(user.getAccountId(), sessionId, fileId, type);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> grantRejected(ResponseStatusException exception) {
        var status = exception.getStatusCode();
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            logger.warning("Cannot issue media grant: ZPLEX_STREAM_HOST is not configured");
        } else {
            logger.fine(() -> "Media grant rejected: " + status.value());
        }
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (status == HttpStatus.UNAUTHORIZED) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        return response.body(ErrorResponse.of(status));
    }
}
