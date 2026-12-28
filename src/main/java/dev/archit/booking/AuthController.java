package dev.archit.booking;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    record Signup(@Email(message = "Enter a valid email address") @NotBlank(message = "Email is required") @Size(max = 254, message = "Email is too long") String email,
                  @NotBlank(message = "Password is required") @Size(min = 12, max = 72, message = "Choose a password between 12 and 72 characters") String password,
                  @NotBlank(message = "Choose Host or Audience") String role) {}
    record Login(@Email(message = "Enter a valid email address") @NotBlank(message = "Email is required") String email,
                 @NotBlank(message = "Password is required") String password) {}
    private final AccountService accounts;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository contextRepository;

    AuthController(AccountService accounts, AuthenticationManager authenticationManager,
                   SecurityContextRepository contextRepository) {
        this.accounts = accounts;
        this.authenticationManager = authenticationManager;
        this.contextRepository = contextRepository;
    }

    @GetMapping("/csrf") Map<String, String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }

    @PostMapping("/signup") @ResponseStatus(HttpStatus.CREATED)
    AccountService.Account signup(@Valid @RequestBody Signup request) {
        return accounts.registerAccount(request.email(), request.password(), request.role().toUpperCase(java.util.Locale.ROOT));
    }

    @PostMapping("/login")
    AccountService.Account login(@Valid @RequestBody Login request, HttpServletRequest servletRequest,
                                 HttpServletResponse servletResponse) {
        Authentication authentication = authenticationManager.authenticate(
            UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password()));
        if (servletRequest.getSession(false) != null) servletRequest.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, servletRequest, servletResponse);
        return accounts.findByEmail(authentication.getName());
    }

    @GetMapping("/me") AccountService.Account me(Authentication authentication) {
        return accounts.findByEmail(authentication.getName());
    }

    @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request, HttpServletResponse response) {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) session.invalidate();
        contextRepository.saveContext(SecurityContextHolder.createEmptyContext(), request, response);
    }
}
