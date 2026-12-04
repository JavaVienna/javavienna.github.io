package wien.java;

import io.quarkiverse.roq.frontmatter.runtime.model.DocumentPage;
import io.quarkiverse.roq.frontmatter.runtime.model.Page;
import io.quarkiverse.roq.frontmatter.runtime.model.RoqCollection;
import io.quarkiverse.roq.frontmatter.runtime.model.Site;
import io.quarkus.arc.Unremovable;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * View logic for the companies list page, as a CDI bean (accessed in Qute via the
 * {@code cdi:} namespace). The sort and the Hall-of-Fame filter (sponsors only) live here in
 * Java, not in the template:
 *   {#for co in cdi:companyView.sortedCompanies} ...
 *   {#for co in cdi:companyView.hallOfFameCompanies} ...
 *
 * Companies are ordered by number of talks (desc), then by most recent talk (desc), then by
 * name (A→Z). The recency key is derived in-memory: each company's speakers (front matter
 * {@code currentSpeakers}/{@code pastSpeakers}) are joined to their talk dates read from the
 * {@code speakers} collection — each talk's {@code eventSlug} is date-prefixed
 * ({@code YYYY-MM-DD-…}), so its first 10 chars sort chronologically as plain strings. This is
 * a proxy: it uses a speaker's most recent talk, which may have been given for a different
 * employer, so the recency tie-break can be slightly off for companies with equal talk counts.
 *
 * Collections are read from the injected {@link Site} (Roq registers it as a synthetic bean;
 * the class itself is {@code @Vetoed}). We inject {@code Instance<Site>} and resolve per call so
 * dev-mode live-reload always sees the current site, not a stale one.
 */
@Named("companyView")
@ApplicationScoped
@Unremovable
public class CompanyView {

    @Inject
    Instance<Site> site;

    /** All companies: talks desc, most recent talk desc, name A→Z. */
    public List<DocumentPage> getSortedCompanies() {
        Map<String, String> lastTalk = speakerLastTalk();
        List<DocumentPage> sorted = new ArrayList<>(companies());
        sorted.sort(byTalksRecencyName(lastTalk));
        return sorted;
    }

    /**
     * Hall of Fame = sponsors only (current or past): active sponsors first, then the rest,
     * each group ordered by talks desc (then recency desc, name A→Z).
     */
    public List<DocumentPage> getHallOfFameCompanies() {
        Map<String, String> lastTalk = speakerLastTalk();
        Comparator<DocumentPage> cmp = Comparator
                .comparing((DocumentPage p) -> truthy(p.data("isCurrentSponsor"))).reversed()
                .thenComparing(byTalksRecencyName(lastTalk));
        return companies().stream()
                .filter(page -> truthy(page.data("isCurrentSponsor")) || truthy(page.data("wasSponsor")))
                .sorted(cmp)
                .toList();
    }

    private RoqCollection companies() {
        return site.get().collections().get("companies");
    }

    /** Company display name -> slug, to link an event's sponsors to their company page. */
    public Map<String, String> getCompanySlugByName() {
        Map<String, String> map = new HashMap<>();
        for (DocumentPage page : companies()) {
            String name = page.data().getString("name");
            String slug = page.data().getString("slug");
            if (name != null && slug != null) map.put(name, slug);
        }
        return map;
    }

    /** Speaker slug -> photo path, from the speakers collection (for company speaker cards). */
    public Map<String, String> getSpeakerPhotos() {
        Map<String, String> map = new HashMap<>();
        RoqCollection speakers = site.get().collections().get("speakers");
        if (speakers == null) return map;
        for (DocumentPage page : speakers) {
            String slug = page.data().getString("slug");
            String photo = page.data().getString("photo");
            if (slug != null && photo != null) map.put(slug, photo);
        }
        return map;
    }

    /** A talk attributed to a company (for the company page's talks column). */
    public record CompanyTalk(String title, String date, String dateDisplay, String eventUrl, String speaker) {
    }

    /**
     * Talks given on behalf of a company, newest first. A talk carries no company link, so it is
     * attributed via the speaker↔company employment window: for each of the company's current/past
     * speakers, take their talks (from the speakers collection) that fall within the speaker's
     * {@code dateRange}. Month-granularity (the front matter only exposes "MMM yyyy"), so a talk in
     * the exact join-boundary month could be mis-attributed — accepted trade-off for staying
     * in-memory (the exact day-level join lives only in the exporter/DB).
     */
    public List<CompanyTalk> talks(Page company) {
        Map<String, JsonArray> bySlug = speakerTalksBySlug();
        Map<String, CompanyTalk> byKey = new LinkedHashMap<>();
        JsonObject data = company.data();
        for (String grp : List.of("currentSpeakers", "pastSpeakers")) {
            JsonArray arr = data.getJsonArray(grp);
            if (arr == null) continue;
            for (Object o : arr) {
                if (!(o instanceof JsonObject s)) continue;
                String slug = s.getString("slug");
                if (slug == null) continue;
                String[] window = window(s.getString("dateRange"));
                JsonArray talks = bySlug.get(slug);
                if (talks == null) continue;
                for (Object to : talks) {
                    if (!(to instanceof JsonObject t)) continue;
                    String eventSlug = t.getString("eventSlug");
                    if (eventSlug == null || eventSlug.length() < 10) continue;
                    String date = eventSlug.substring(0, 10);
                    String ym = date.substring(0, 7);
                    if (window[0] != null && ym.compareTo(window[0]) < 0) continue;
                    if (window[1] != null && ym.compareTo(window[1]) > 0) continue;
                    byKey.putIfAbsent(eventSlug + "|" + t.getString("title"), new CompanyTalk(
                            t.getString("title"), date, t.getString("dateDisplay"),
                            "/events/" + eventSlug + "/", s.getString("name")));
                }
            }
        }
        List<CompanyTalk> list = new ArrayList<>(byKey.values());
        list.sort(Comparator.comparing(CompanyTalk::date).reversed());
        return list;
    }

    private Map<String, JsonArray> speakerTalksBySlug() {
        Map<String, JsonArray> map = new HashMap<>();
        RoqCollection speakers = site.get().collections().get("speakers");
        if (speakers == null) return map;
        for (DocumentPage page : speakers) {
            String slug = page.data().getString("slug");
            JsonArray talks = page.data().getJsonArray("talks");
            if (slug != null && talks != null) map.put(slug, talks);
        }
        return map;
    }

    private static final DateTimeFormatter MONTH_YEAR =
            DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);

    /** "Apr 2012 - Present" -> {"2012-04", null}; "Jun 2024 - Dec 2024" -> {"2024-06","2024-12"}. */
    private static String[] window(String dateRange) {
        if (dateRange == null) return new String[]{null, null};
        String[] parts = dateRange.split(" - ");
        return new String[]{parts.length > 0 ? ym(parts[0]) : null, parts.length > 1 ? ym(parts[1]) : null};
    }

    private static String ym(String s) {
        s = s.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("Present")) return null;
        try {
            return YearMonth.parse(s, MONTH_YEAR).toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Speaker slug -> most recent talk date ("YYYY-MM-DD"), from the speakers collection. */
    private Map<String, String> speakerLastTalk() {
        Map<String, String> map = new HashMap<>();
        RoqCollection speakers = site.get().collections().get("speakers");
        if (speakers == null) return map;
        for (DocumentPage page : speakers) {
            String slug = page.data().getString("slug");
            if (slug == null) continue;
            String latest = null;
            for (String date : talkDates(page.data().getJsonArray("talks"))) {
                if (latest == null || date.compareTo(latest) > 0) latest = date;
            }
            if (latest != null) map.put(slug, latest);
        }
        return map;
    }

    /** talks desc, then most recent talk desc (no-talk companies last), then name A→Z. */
    private static Comparator<DocumentPage> byTalksRecencyName(Map<String, String> lastTalk) {
        return Comparator
                .comparingInt((DocumentPage p) -> totalTalks(p)).reversed()
                .thenComparing(p -> companyRecency(p, lastTalk),
                        Comparator.nullsLast(Comparator.<String>reverseOrder()))
                .thenComparing(p -> p.title() == null ? "" : p.title(), String.CASE_INSENSITIVE_ORDER);
    }

    private static int totalTalks(DocumentPage page) {
        Integer v = page.data().getInteger("totalTalks");
        return v == null ? 0 : v;
    }

    /** Most recent talk date across this company's current + past speakers; null if none. */
    private static String companyRecency(DocumentPage company, Map<String, String> lastTalk) {
        String best = null;
        for (String slug : speakerSlugs(company)) {
            String date = lastTalk.get(slug);
            if (date != null && (best == null || date.compareTo(best) > 0)) best = date;
        }
        return best;
    }

    private static List<String> speakerSlugs(DocumentPage company) {
        List<String> slugs = new ArrayList<>();
        collectSlugs(company.data().getJsonArray("currentSpeakers"), slugs);
        collectSlugs(company.data().getJsonArray("pastSpeakers"), slugs);
        return slugs;
    }

    private static void collectSlugs(JsonArray speakers, List<String> out) {
        if (speakers == null) return;
        for (Object o : speakers) {
            if (o instanceof JsonObject s && s.getString("slug") != null) out.add(s.getString("slug"));
        }
    }

    /** Date prefixes ("YYYY-MM-DD") of each talk's event slug. */
    private static List<String> talkDates(JsonArray talks) {
        List<String> dates = new ArrayList<>();
        if (talks == null) return dates;
        for (Object o : talks) {
            if (o instanceof JsonObject t) {
                String slug = t.getString("eventSlug");
                if (slug != null && slug.length() >= 10 && slug.charAt(4) == '-' && slug.charAt(7) == '-') {
                    dates.add(slug.substring(0, 10));
                }
            }
        }
        return dates;
    }

    private static boolean truthy(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(String.valueOf(value));
    }
}
