package wien.java;

import io.quarkus.arc.Unremovable;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Per-event Meetup banner images, accessed in Qute via {@code cdi:eventBanners.map.get(ev.url)}.
 *
 * <p>Static-site-only overlay: the banners are scraped from each event's Meetup page by
 * {@code tools/ScrapeEventBanners.java} (NOT the exporter / raffle DB). The url->banner map is a
 * committed classpath resource ({@code src/main/resources/event-banners/banners.json}) and the
 * images live under {@code public/event-banners/} — both OUTSIDE the directories the exporter
 * rsyncs with {@code --delete} ({@code content/*}, {@code data/}, {@code public/img/}), so a
 * content re-export never prunes them.
 *
 * <p>Key is the event card's root-relative url ({@code /events/<slug>/}); value is the
 * root-relative banner path ({@code /event-banners/<slug>.<ext>}), wrapped in {@code site.url(...)}
 * by the template. Absent file = feature off (empty map); malformed JSON fails the build loudly.
 */
@Named("eventBanners")
@ApplicationScoped
@Unremovable
public class EventBanners {

    private final Map<String, String> map = new HashMap<>();

    @PostConstruct
    void load() {
        for (Object o : readArray("event-banners/banners.json")) {
            if (o instanceof JsonObject e) {
                String url = e.getString("url");
                String banner = e.getString("banner");
                if (url != null && banner != null) map.put(url, banner);
            }
        }
    }

    public Map<String, String> getMap() {
        return map;
    }

    /** Absent resource -> empty array (banners optional); malformed JSON throws (fail loud). */
    private static JsonArray readArray(String resource) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            if (in == null) return new JsonArray();
            return new JsonArray(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read " + resource, ex);
        }
    }
}
