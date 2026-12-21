package zechs.zplex.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import zechs.zplex.auth.exception.JwtTokenNotValid;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.service.TokenService;
import zechs.zplex.auth.utils.JwtUtil;

import java.io.IOException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private static final Logger logger = Logger.getLogger(JwtAuthenticationFilter.class.getName());

    private final JwtUtil jwtUtil;
    private final TokenService tokenService;

    public JwtAuthenticationFilter(JwtUtil jwtUtil, TokenService tokenService) {
        this.jwtUtil = jwtUtil;
        this.tokenService = tokenService;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);

        if (authHeader == null || !authHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            JwtUtil.AccessSession credentials = jwtUtil.parseAccessToken(authHeader.substring(7));
            User user = tokenService.authenticate(credentials).orElse(null);
            if (user == null) {
                logger.fine("Access session rejected");
                sendUnauthorized(response);
                return;
            }
            List<GrantedAuthority> authorities = user.getCapabilitiesAsEnum().stream()
                    .<GrantedAuthority>map(capability -> new SimpleGrantedAuthority(capability.getIdAsString()))
                    .toList();
            var authentication = UsernamePasswordAuthenticationToken.authenticated(user, null, authorities);
            authentication.setDetails(credentials.sessionId());
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
        } catch (JwtTokenNotValid exception) {
            sendUnauthorized(response);
            return;
        } catch (DataAccessException e) {
            logger.log(Level.WARNING, "Session database lookup failed ({0})", e.getClass().getSimpleName());
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(
                    "{\"code\":\"service_unavailable\",\"message\":\"Database temporarily unavailable.\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    public static void sendUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":\"unauthorized\",\"message\":\"Authentication required.\"}");
    }
}
