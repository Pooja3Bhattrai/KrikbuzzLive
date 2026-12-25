package com.krikbuzz.auth;

import com.krikbuzz.common.ApiException;
import com.krikbuzz.ratelimit.Counter;
import com.krikbuzz.ratelimit.RateLimiter;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Limits failed logins with three counters, because each one alone is easy to get around:
 * account from one address (strict), account from anywhere (many addresses, one victim), address (one guess at many accounts).
 */
@Component
public class LoginGuard {
    private static final int IPV6_NETWORK_BYTES = 8;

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

    /** One home connection usually owns a whole IPv6 /64, which is 2^64 addresses, so those count as one. */
    static String network(String address) {
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress(); // always a literal address, so no DNS lookup
            return HexFormat.of().formatHex(bytes.length == 4 ? bytes : Arrays.copyOf(bytes, IPV6_NETWORK_BYTES));
        } catch (UnknownHostException e) {
            return address;
        }
    }

    /** Keeps emails and addresses out of Redis, and keeps keys short however long the input is. */
    private static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java platform has SHA-256
        }
    }
}
