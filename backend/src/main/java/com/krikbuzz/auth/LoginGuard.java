package com.krikbuzz.auth;

import static com.krikbuzz.ratelimit.ClientKeys.hash;
import static com.krikbuzz.ratelimit.ClientKeys.network;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.ratelimit.Counter;
import com.krikbuzz.ratelimit.RateLimiter;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Limits failed logins with three counters, because each one alone is easy to get around:
 * account from one address (strict), account from anywhere (many addresses, one victim), address (one guess at many accounts).
 */
@Component
public class LoginGuard {
    private final RateLimiter limiter;
    private final LoginLimitProperties limits;

    public LoginGuard(RateLimiter limiter, LoginLimitProperties limits) {
        this.limiter = limiter;
        this.limits = limits;
    }

    /**
     * Runs the login if there is an attempt left. The attempt is counted before the password is checked and given back
     * unless the password was wrong. Counting afterwards would let 40 simultaneous guesses all start at "0 failures".
     */
    <T> T attempt(String email, String address, Supplier<T> login) {
        String account = AuthService.normalize(email); // the same spelling rules as the login itself
        String network = network(address);
        RateLimiter.Permit permit = limiter.take(
                new Counter("login:account-from-address:" + hash(account + "|" + network), limits.accountFromAddress()),
                new Counter("login:account:" + hash(account), limits.account()),
                new Counter("login:address:" + hash(network), limits.address()));
        boolean wrongPassword = false;
        try {
            return login.get();
        } catch (ApiException e) {
            wrongPassword = e.getStatus() == HttpStatus.UNAUTHORIZED;
            throw e;
        } finally {
            if (!wrongPassword) { // success, or our own failure such as a database outage
                permit.giveBack();
            }
        }
    }
}
