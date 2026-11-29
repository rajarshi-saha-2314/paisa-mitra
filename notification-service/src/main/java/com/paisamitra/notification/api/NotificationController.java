package com.paisamitra.notification.api;

import com.paisamitra.notification.store.NotificationStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Ops views (OPS/ADMIN, enforced in SecurityConfig): the "Notifications log" and alert feed of the web dashboard. */
@RestController
public class NotificationController {

    private final NotificationStore store;

    public NotificationController(NotificationStore store) {
        this.store = store;
    }

    @GetMapping("/api/v1/notifications")
    public List<Map<String, Object>> notifications(@RequestParam(required = false) String recipient,
                                                   @RequestParam(required = false) String channel,
                                                   @RequestParam(defaultValue = "50") int limit) {
        return store.recentNotifications(recipient, channel, Math.min(Math.max(limit, 1), 200));
    }

    @GetMapping("/api/v1/notifications/alerts")
    public List<Map<String, Object>> alerts(@RequestParam(defaultValue = "50") int limit) {
        return store.recentAlerts(Math.min(Math.max(limit, 1), 200));
    }
}
