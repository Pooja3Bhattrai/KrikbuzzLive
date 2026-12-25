package com.krikbuzz.ratelimit;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/** Turns personal data into rate limit keys. */
public final class ClientKeys {
    private static final int IPV6_NETWORK_BYTES = 8;

    private ClientKeys() { }

    /** One home connection usually owns a whole IPv6 /64, which is 2^64 addresses, so those count as one. */
    public static String network(String address) {
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress(); // always a literal address, so no DNS lookup
            return HexFormat.of().formatHex(bytes.length == 4 ? bytes : Arrays.copyOf(bytes, IPV6_NETWORK_BYTES));
        } catch (UnknownHostException e) {
            return address;
        }
    }

    /** Keeps emails and addresses out of Redis, and keeps keys short however long the input is. */
    public static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java platform has SHA-256
        }
    }
}
