package ua.obs.loan.infrastructure.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.UUID;

/** Identity resolved by Auth. The bearer credential never enters JSON or diagnostics. */
public record Actor(UUID userId, UUID profileId, UUID clientId, @JsonIgnore String token) {
    public Actor {
        if (userId == null || profileId == null || clientId == null || !validToken(token))
            throw new AccessProblem(401, "INVALID_ACCESS_CONTEXT");
    }

    public static boolean validToken(String token) {
        return token != null && !token.isBlank() && token.length() <= 8192
                && token.codePoints().noneMatch(value -> Character.isWhitespace(value) || Character.isISOControl(value));
    }

    @Override public String toString() {
        return "Actor[userId=" + userId + ", profileId=" + profileId + ", clientId=" + clientId + "]";
    }
}
