package com.krikbuzz.realtime;

import com.krikbuzz.match.MatchReader;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

/** Checks matchId and since while the request is still plain HTTP, so a bad one gets a normal 400 or 404. */
@Component
public class MatchHandshake implements HandshakeInterceptor {
    static final String MATCH_ID = "matchId";
    static final String SINCE = "since";

    private final MatchReader reader;

    public MatchHandshake(MatchReader reader) {
        this.reader = reader;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) {
        MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams();
        String matchId = query.getFirst(MATCH_ID);
        String sinceText = query.getFirst(SINCE);
        if (matchId == null || matchId.isBlank() || (sinceText != null && !sinceText.matches("\\d{1,18}"))) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }
        Optional<Long> lastSeq = reader.lastSeq(matchId);
        if (lastSeq.isEmpty()) {
            response.setStatusCode(HttpStatus.NOT_FOUND);
            return false;
        }
        // Without since: live balls only. A since from the future would hide real balls, so it is capped.
        long since = sinceText == null ? lastSeq.get() : Math.min(Long.parseLong(sinceText), lastSeq.get());
        attributes.put(MATCH_ID, matchId);
        attributes.put(SINCE, since);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                               Exception exception) { }
}
