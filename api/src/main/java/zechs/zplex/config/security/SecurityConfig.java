package zechs.zplex.config.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;
import zechs.zplex.common.capability.Capabilities;
import zechs.zplex.common.model.ErrorResponse;
import zechs.zplex.security.JwtAuthenticationFilter;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper mapper) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(customizer -> customizer.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(configurer -> configurer
                        .authenticationEntryPoint(
                                (request, response, exception) -> JwtAuthenticationFilter.sendUnauthorized(response))
                        .accessDeniedHandler((request, response, exception) -> {
                            response.setStatus(HttpStatus.FORBIDDEN.value());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            mapper.writeValue(response.getOutputStream(), ErrorResponse.of(HttpStatus.FORBIDDEN));
                        }))
                .authorizeHttpRequests(auth -> auth
                        // Public access
                        .requestMatchers(Endpoints.SWAGGER).permitAll()
                        .requestMatchers(Endpoints.PUBLIC).permitAll()

                        .requestMatchers("/api/auth/logout", "/api/auth/logout/all",
                                "/api/auth/me", "/api/auth/me/password")
                        .authenticated()

                        // Short-lived stream grants
                        .requestMatchers("/api/stream/grant/{fileId}", "/api/download/grant/{fileId}")
                        .authenticated()

                        // Admin endpoints
                        .requestMatchers("/api/auth/signup")
                        .hasAuthority(Capabilities.UPDATE_USERS_CAPABILITIES.getIdAsString())

                        .requestMatchers("/api/auth/admin/users/{username}/capabilities",
                                "/api/auth/admin/users/{username}/password")
                        .hasAuthority(Capabilities.UPDATE_USERS_CAPABILITIES.getIdAsString())

                        .requestMatchers("/api/auth/admin/users")
                        .hasAuthority(Capabilities.UPDATE_USERS_CAPABILITIES.getIdAsString())

                        .requestMatchers("/api/auth/admin/users/{username}/access")
                        .hasAuthority(Capabilities.UPDATE_USERS_CAPABILITIES.getIdAsString())

                        .requestMatchers("/api/auth/admin/users/{username}/blacklist")
                        .hasAuthority(Capabilities.UPDATE_USERS_CAPABILITIES.getIdAsString())

                        .requestMatchers("/api/auth/admin/users/{username}/blacklist/{mediaType}/{tmdbId}")
                        .hasAuthority(Capabilities.UPDATE_USERS_CAPABILITIES.getIdAsString())

                        .requestMatchers("/api/auth/admin/users/{username}")
                        .hasAuthority(Capabilities.DELETE_USERS.getIdAsString())

                        // View content
                        .requestMatchers(Endpoints.VIEW)
                        .hasAuthority(Capabilities.VIEW.getIdAsString())

                        // Capabilities endpoints
                        .requestMatchers("/api/config/capabilities")
                        .hasAnyAuthority(Capabilities.getAllCapabilities().stream()
                                .map(cap -> String.valueOf(cap.getId()))
                                .toArray(String[]::new))

                        // Config endpoint
                        .requestMatchers("/api/config")
                        .hasAnyAuthority(
                                Capabilities.VIEW.getIdAsString(),
                                Capabilities.STREAM.getIdAsString(),
                                Capabilities.DOWNLOAD.getIdAsString(),
                                Capabilities.MANAGE_CONTENT.getIdAsString()
                        )

                        // Personal watch state (all methods require VIEW)
                        .requestMatchers("/api/me/**")
                        .hasAuthority(Capabilities.VIEW.getIdAsString())

                        // Deny everything else
                        .anyRequest().denyAll()
                );

        http.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${zplex.cors.allowed-origins:}") String allowedOrigins) {
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

}
