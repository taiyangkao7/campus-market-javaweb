package com.campus.market.common.web;

import java.net.URI;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.common.auth.SessionManager;
import com.campus.market.common.auth.TeamDownloadAccess;

@RestController
public class TeamDownloadAuthorizationController {
    private final SessionManager sessions;
    private final TeamDownloadAccess access;

    public TeamDownloadAuthorizationController(SessionManager sessions, TeamDownloadAccess access) {
        this.sessions = sessions;
        this.access = access;
    }

    // Caddy checks this endpoint before serving every download page, metadata file and ZIP.
    // PublicEndpoint permits our login redirect; the interceptor still refreshes any session from the DB.
    @PublicEndpoint
    @GetMapping("/internal/team-download-access")
    public ResponseEntity<Void> authorize(HttpServletRequest request) {
        var user = sessions.current(request);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.FOUND).cacheControl(CacheControl.noStore())
                    .location(URI.create(request.getContextPath() + "/login?required=true")).build();
        }
        return ResponseEntity.status(access.allows(user) ? HttpStatus.NO_CONTENT : HttpStatus.FORBIDDEN)
                .cacheControl(CacheControl.noStore()).build();
    }
}
