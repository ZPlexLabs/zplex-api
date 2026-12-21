package zechs.zplex.media.model;

import com.fasterxml.jackson.annotation.JsonAlias;

public record Studio(
        String id,
        String name,
        @JsonAlias("logo_path") String logoPath,
        @JsonAlias("origin_country") String originCountry
) {
}