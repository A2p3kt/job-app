package dev.toluwalase.jobapp.security;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.toluwalase.jobapp.domain.AppUser;
import dev.toluwalase.jobapp.domain.AppUserRepository;

/**
 * Loads {@link AppUser} accounts for Spring Security by username or email.
 * <p>
 * The returned principal's name is always the canonical username, so controllers can
 * rely on {@code Principal#getName()} regardless of which identifier was typed.
 * Also persists re-encoded hashes when Spring Security upgrades a legacy password.
 */
@Service
public class AppUserDetailsService implements UserDetailsService, UserDetailsPasswordService {

    private static final Logger log = LoggerFactory.getLogger(AppUserDetailsService.class);

    private final AppUserRepository userRepository;

    public AppUserDetailsService(AppUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String identifier) {
        return findAccount(identifier)
                .map(AppUserDetailsService::toUserDetails)
                .orElseThrow(() -> new UsernameNotFoundException("No account for identifier"));
    }

    @Override
    @Transactional
    public UserDetails updatePassword(UserDetails user, String newPassword) {
        AppUser account = userRepository.findByUsername(user.getUsername())
                .orElseThrow(() -> new UsernameNotFoundException("Account disappeared during sign-in"));
        account.setPasswordHash(newPassword);
        userRepository.save(account);
        log.info("Upgraded password hash encoding for user '{}'", account.getUsername());
        return toUserDetails(account);
    }

    private Optional<AppUser> findAccount(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }
        String trimmed = identifier.trim();
        Optional<AppUser> byUsername = userRepository.findByUsername(trimmed);
        return byUsername.isPresent()
                ? byUsername
                : userRepository.findByEmail(trimmed.toLowerCase(Locale.ROOT));
    }

    static UserDetails toUserDetails(AppUser account) {
        String role = (account.getRole() == null || account.getRole().isBlank()) ? "ROLE_USER" : account.getRole();
        // Accounts without a local password (e.g. future OAuth users) cannot use form login.
        boolean hasLocalPassword = account.getPasswordHash() != null && !account.getPasswordHash().isBlank();
        return User.withUsername(account.getUsername())
                .password(hasLocalPassword ? account.getPasswordHash() : "")
                .disabled(!hasLocalPassword)
                .authorities(List.of(new SimpleGrantedAuthority(role)))
                .build();
    }
}
