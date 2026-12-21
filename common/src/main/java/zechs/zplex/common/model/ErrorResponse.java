package zechs.zplex.common.model;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Locale;

public record ErrorResponse(String code, String message) {

    public static ErrorResponse of(HttpStatus status, String message) {
        return new ErrorResponse(status.name().toLowerCase(Locale.ROOT), message);
    }

    public static ErrorResponse of(HttpStatusCode status) {
        HttpStatus known = HttpStatus.resolve(status.value());
        return known == null ? new ErrorResponse("request_failed", "The request failed.")
                : of(known, known.getReasonPhrase());
    }

    public ErrorResponse(String message) {
        this("request_failed", message);
    }
}
