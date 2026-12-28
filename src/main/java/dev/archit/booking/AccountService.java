package dev.archit.booking;

import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
class AccountService implements UserDetailsService {
    record Account(UUID id, String email, String role) {}
    private final JdbcClient jdbc;
    private final PasswordEncoder passwordEncoder;

    AccountService(JdbcClient jdbc, PasswordEncoder passwordEncoder) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
    }

    Account registerAccount(String email, String password, String requestedRole) {
        if (!requestedRole.equals("HOST") && !requestedRole.equals("AUDIENCE"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose Host or Audience");
        String normalizedEmail = email.strip().toLowerCase(Locale.ROOT);
        try {
            return jdbc.sql("INSERT INTO app_user (email, password_hash, role) VALUES (:email, :hash, :role) RETURNING id, email, role")
                .param("email", normalizedEmail).param("hash", passwordEncoder.encode(password))
                .param("role", requestedRole)
                .query((row, index) -> new Account(row.getObject("id", UUID.class), row.getString("email"), row.getString("role"))).single();
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
        }
    }

    Account findByEmail(String email) {
        return jdbc.sql("SELECT id, email, role FROM app_user WHERE email = :email")
            .param("email", email.strip().toLowerCase(Locale.ROOT))
            .query((row, index) -> new Account(row.getObject("id", UUID.class), row.getString("email"), row.getString("role")))
            .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found"));
    }

    @Override public UserDetails loadUserByUsername(String email) {
        return jdbc.sql("SELECT email, password_hash, role FROM app_user WHERE email = :email")
            .param("email", email.strip().toLowerCase(Locale.ROOT))
            .query((row, index) -> User.withUsername(row.getString("email")).password(row.getString("password_hash"))
                .roles(row.getString("role")).build())
            .optional().orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

}
