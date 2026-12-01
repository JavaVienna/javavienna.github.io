///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 21
//DEPS com.fasterxml.jackson.core:jackson-databind:2.17.2

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scrape the Meetup event banner (og:image) for every event and download it locally.
 *
 * Static-site-only OVERLAY — independent of the exporter and the raffle DB. Reads each
 * content/events/<slug>.md front matter for `slug` + `meetupUrl`, fetches the Meetup page,
 * takes its og:image (only real uploaded event photos: secure.meetupstatic.com/photos/event/…),
 * downloads it to public/event-banners/<slug>.<ext>, and writes the url->banner map to
 * src/main/resources/event-banners/banners.json (read at build time by EventBanners.java).
 *
 * Both output dirs sit OUTSIDE the exporter's rsync --delete targets (public/img, data,
 * content/*), so a content re-export never prunes them. Re-run any time to refresh.
 *
 * Privacy: fetches with a generic browser User-Agent (never identifies the site/project) and
 * stores images locally so the published pages do not hotlink secure.meetupstatic.com.
 *
 * Run from the java-wien dir:  jbang tools/ScrapeEventBanners.java
 */
public class ScrapeEventBanners {

    static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    static final Pattern OG_IMAGE = Pattern.compile(
            "<meta[^>]*property=\"og:image\"[^>]*content=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    // Only real uploaded event photos — not a generic Meetup default.
    static final Pattern EVENT_PHOTO = Pattern.compile(
            "^https://secure\\.meetupstatic\\.com/photos/event/.+", Pattern.CASE_INSENSITIVE);

    static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public static void main(String[] args) throws Exception {
        Path root = Path.of(".").toAbsolutePath().normalize();
        Path eventsDir = root.resolve("content/events");
        Path imgDir = root.resolve("public/event-banners");
        Path jsonOut = root.resolve("src/main/resources/event-banners/banners.json");
        Files.createDirectories(imgDir);
        Files.createDirectories(jsonOut.getParent());

        HttpClient http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15)).build();

        // Start clean: this dir holds only our generated banners, so stale files never linger.
        if (Files.isDirectory(imgDir)) {
            try (var s = Files.list(imgDir)) {
                for (Path p : s.toList()) Files.deleteIfExists(p);
            }
        }

        List<Path> files = new ArrayList<>();
        try (var s = Files.list(eventsDir)) {
            s.filter(p -> p.getFileName().toString().endsWith(".md")).sorted().forEach(files::add);
        }

        // Phase 1: resolve each event's og:image (no downloads yet).
        List<String[]> raw = new ArrayList<>(); // {slug, photoUrl}
        Map<String, Integer> freq = new LinkedHashMap<>();
        int noUrl = 0, noPhoto = 0, failed = 0;
        for (Path f : files) {
            Map<String, String> fm = frontMatter(f);
            String slug = fm.get("slug");
            String meetupUrl = fm.get("meetupUrl");
            if (slug == null) continue;
            if (meetupUrl == null || meetupUrl.isBlank() || meetupUrl.equals("null")) { noUrl++; continue; }

            String photoUrl;
            try {
                photoUrl = ogImage(http, meetupUrl);
            } catch (Exception e) {
                System.out.printf("  ! %-55s fetch failed: %s%n", slug, e.getMessage());
                failed++;
                continue;
            }
            if (photoUrl == null || !EVENT_PHOTO.matcher(photoUrl).matches()) { noPhoto++; continue; }
            raw.add(new String[]{slug, photoUrl});
            freq.merge(photoUrl, 1, Integer::sum);
            Thread.sleep(400); // be polite to Meetup
        }

        // Phase 2: a genuine per-event banner is UNIQUE to that event. An image shared by several
        // events is Meetup's group-default (shown when an event has no own photo) — skip it.
        List<Map<String, Object>> entries = new ArrayList<>();
        int ok = 0, shared = 0;
        for (String[] r : raw) {
            String slug = r[0], photoUrl = r[1];
            if (freq.get(photoUrl) > 1) { shared++; continue; }
            String ext = ext(photoUrl);
            Path dest = imgDir.resolve(slug + "." + ext);
            try {
                download(http, photoUrl, dest);
            } catch (Exception e) {
                System.out.printf("  ! %-55s download failed: %s%n", slug, e.getMessage());
                failed++;
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("slug", slug);
            entry.put("url", "/events/" + slug + "/");
            entry.put("banner", "/event-banners/" + slug + "." + ext);
            entry.put("source", photoUrl);
            entries.add(entry);
            ok++;
            System.out.printf("  + %-55s %s%n", slug, photoUrl);
        }

        JSON.writeValue(jsonOut.toFile(), entries);
        System.out.printf("%nDone: %d banners, %d shared/default (skipped), %d no meetupUrl, "
                        + "%d no event photo, %d failed. Wrote %s%n",
                ok, shared, noUrl, noPhoto, failed, jsonOut);
    }

    /** Minimal front-matter scalar reader: lines `key: value` inside the leading --- block. */
    static Map<String, String> frontMatter(Path f) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        List<String> lines = Files.readAllLines(f);
        if (lines.isEmpty() || !lines.get(0).trim().equals("---")) return m;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.trim().equals("---")) break;
            if (line.startsWith(" ") || line.startsWith("\t")) continue; // skip nested
            int c = line.indexOf(':');
            if (c <= 0) continue;
            String key = line.substring(0, c).trim();
            String val = line.substring(c + 1).trim();
            if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) {
                val = val.substring(1, val.length() - 1);
            }
            m.putIfAbsent(key, val);
        }
        return m;
    }

    static String ogImage(HttpClient http, String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", UA).header("Accept", "text/html")
                .timeout(Duration.ofSeconds(25)).GET().build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) return null;
        Matcher mt = OG_IMAGE.matcher(res.body());
        return mt.find() ? mt.group(1) : null;
    }

    static void download(HttpClient http, String url, Path dest) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", UA).timeout(Duration.ofSeconds(30)).GET().build();
        HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode());
        Files.write(dest, res.body());
    }

    static String ext(String url) {
        String path = url.replaceAll("\\?.*$", "").toLowerCase();
        if (path.endsWith(".webp")) return "webp";
        if (path.endsWith(".png")) return "png";
        if (path.endsWith(".jpeg") || path.endsWith(".jpg")) return "jpg";
        return "jpg";
    }
}
