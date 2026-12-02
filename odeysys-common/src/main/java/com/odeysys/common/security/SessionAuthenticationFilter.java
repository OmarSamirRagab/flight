package com.odeysys.common.security;

import com.odeysys.common.user.entity.User;
import com.odeysys.common.user.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * Authenticates a request from the legacy-style HttpSession: a {@link SessionUser} under
 * {@link SessionAttributes#LOGGEDIN_USER}. Like legacy {@code SessionExpirationFilter}, it re-checks the user on every
 * request: the account must still be active and the password must not have changed since login. If any check fails
 * the request stays anonymous, and the security entry point answers protected paths.
 *
 * <p>Not a bean on purpose (a filter bean would also be registered with the servlet container); each app adds it to
 * its security filter chain.
 */
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final UserRepository userRepository;

    public SessionAuthenticationFilter(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(SessionAttributes.LOGGEDIN_USER) instanceof SessionUser user
                && isStillValid(user, session)) {
            String[] authorities = Arrays.stream(user.getRoles()).map(role -> "ROLE_" + role).toArray(String[]::new);
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    user, null, AuthorityUtils.createAuthorityList(authorities)));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }

    private boolean isStillValid(SessionUser sessionUser, HttpSession session) {
        if (sessionUser.getUserId() == null) {
            return false;
        }
        Optional<User> user = userRepository.findById(sessionUser.getUserId());
        if (user.isEmpty() || !user.get().isActive()) {
            return false;
        }
        Object passwordChangedAtLogin = session.getAttribute(SessionAttributes.LAST_MODIFIED_PASS_DATE);
        // Legacy: only a non-null LAST_MODIFIED_PASS_TIME that differs from the login-time value ends the session.
        return user.get().getLastModifiedPassTime() == null
                || Objects.equals(user.get().getLastModifiedPassTime(), passwordChangedAtLogin);
    }
}
