package com.krikbuzz.web;

import com.krikbuzz.domain.UserEntity;
import com.krikbuzz.repo.UserRepository;
import com.krikbuzz.security.JwtService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record SignupReq(@NotBlank @Email @Size(max = 255) String email,
                            @NotBlank @Size(min = 6, max = 72) String password,
                            @NotBlank @Size(max = 60) String name) {}
    public record LoginReq(@NotBlank String email, @NotBlank String password) {}

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public AuthController(UserRepository users, PasswordEncoder encoder, JwtService jwt) {
        this.users = users; this.encoder = encoder; this.jwt = jwt;
    }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> signup(@Valid @RequestBody SignupReq r) {
        String email = r.email().trim().toLowerCase();
        if (users.findByEmailIgnoreCase(email).isPresent())
            throw new ApiException(HttpStatus.CONFLICT, "email_taken", "Email already registered");
        UserEntity u = new UserEntity();
        u.email = email; u.name = r.name().trim(); u.passwordHash = encoder.encode(r.password());
        u.role = "fan"; // public signup can only ever create fans
        try { users.save(u); }
        catch (DataIntegrityViolationException e) { throw new ApiException(HttpStatus.CONFLICT, "email_taken", "Email already registered"); }
        return response(u);
    }

    @PostMapping("/login")
    public Map<String, Object> login(@Valid @RequestBody LoginReq r) {
        UserEntity u = users.findByEmailIgnoreCase(r.email().trim()).orElse(null);
        if (u == null || !encoder.matches(r.password(), u.passwordHash))
            throw new ApiException(HttpStatus.UNAUTHORIZED, "invalid_credentials", "Wrong email or password");
        return response(u);
    }

    private Map<String, Object> response(UserEntity u) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", u.id); user.put("email", u.email); user.put("name", u.name); user.put("role", u.role);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", jwt.issue(u));
        out.put("user", user);
        return out;
    }
}
