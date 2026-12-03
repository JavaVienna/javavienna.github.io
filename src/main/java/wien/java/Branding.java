package wien.java;

import io.quarkiverse.roq.frontmatter.runtime.model.DocumentPage;
import io.quarkiverse.roq.frontmatter.runtime.model.RoqCollection;
import io.quarkiverse.roq.frontmatter.runtime.model.Site;
import io.quarkus.arc.Unremovable;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Optional, hand-maintained company/speaker branding (LinkedIn-style banner + icon), accessed in
 * Qute via the {@code cdi:} namespace as {@code cdi:branding.companies.get(page.data.slug)} and
 * {@code cdi:branding.speakers.get(page.data.slug)}.
 *
 * <p>This is a static-site-only overlay: it is NOT produced by the exporter and the raffle/Vaadin
 * admin knows nothing about it. Each entity's branding is one optional markdown file in a
 * <strong>hidden</strong> Roq collection ({@code content/company-branding/<slug>.md},
 * {@code content/speaker-branding/<slug>.md}; {@code site.collections.*.hidden=true} in
 * {@code application.properties}). Hidden means: not published as its own route, only read here at
 * build time. The files sit OUTSIDE {@code content/companies} / {@code content/speakers}, which the
 * exporter rsyncs with {@code --delete}; images live under {@code public/branding/} (outside the
 * synced {@code public/img/}). So a content re-export never touches the overlay. See
 * {@code public/branding/README.md}.
 *
 * <p>No file for a slug = no branding (the layout falls back to the plain header). We read the
 * collection via the injected {@link Site} (resolved per call so dev-mode live-reload sees the
 * current site), exactly like {@link CompanyView}.
 */
@Named("branding")
@ApplicationScoped
@Unremovable
public class Branding {

    /**
     * Paths are site-root-absolute ("/branding/..."); the layout wraps them in {@code site.url(...)}.
     * {@code enableBranding} is a nullable override: {@code null} = follow the default policy (company:
     * on only for sponsors; speaker: on), {@code true}/{@code false} = force the branded header on/off.
     */
    public record CompanyBrand(String icon, String banner, String bannerAlt, String linkedinUrl,
                               String jobsUrl, Boolean enableBranding) {
    }

    public record Slide(String src, String alt) {
    }

    public record SpeakerBrand(List<Slide> images, int intervalSeconds, String bannerAlt,
                               Boolean enableBranding) {
        public boolean hasImages() {
            return images != null && !images.isEmpty();
        }
    }

    @Inject
    Instance<Site> site;

    public Map<String, CompanyBrand> getCompanies() {
        Map<String, CompanyBrand> map = new HashMap<>();
        for (DocumentPage page : documents("company-branding")) {
            JsonObject d = page.data();
            String slug = d.getString("slug");
            if (slug == null) continue;
            map.put(slug, new CompanyBrand(
                    d.getString("icon"),
                    d.getString("banner"),
                    d.getString("bannerAlt"),
                    d.getString("linkedinUrl"),
                    d.getString("jobsUrl"),
                    d.getBoolean("enableBranding")));
        }
        return map;
    }

    public Map<String, SpeakerBrand> getSpeakers() {
        Map<String, SpeakerBrand> map = new HashMap<>();
        for (DocumentPage page : documents("speaker-branding")) {
            JsonObject d = page.data();
            String slug = d.getString("slug");
            if (slug == null) continue;
            Integer interval = d.getInteger("intervalSeconds");
            map.put(slug, new SpeakerBrand(
                    slides(d.getJsonArray("images")),
                    interval == null ? 0 : interval,
                    d.getString("bannerAlt"),
                    d.getBoolean("enableBranding")));
        }
        return map;
    }

    /**
     * Slugs whose detail page renders a branded header. This is the single source of truth for "is
     * this page branded": the company/speaker layouts use it for the header, and the shared
     * {@code main.html} uses it to drop its redundant page-title bar so the banner is the top.
     *
     * <p>Policy: a company shows branding only if it has a banner AND (its {@code enableBranding}
     * override if set, else it is a current/past sponsor — so branding is a sponsor perk by default).
     * A speaker shows branding if it has images AND ({@code enableBranding} if set, else on).
     */
    public Set<String> getBrandedSlugs() {
        Set<String> slugs = new HashSet<>();
        Map<String, Boolean> sponsor = companySponsorMap();
        getCompanies().forEach((slug, b) -> {
            if (b.banner() == null) return;
            boolean on = b.enableBranding() != null ? b.enableBranding()
                    : Boolean.TRUE.equals(sponsor.get(slug));
            if (on) slugs.add(slug);
        });
        getSpeakers().forEach((slug, b) -> {
            if (!b.hasImages()) return;
            boolean on = b.enableBranding() == null || b.enableBranding();
            if (on) slugs.add(slug);
        });
        return slugs;
    }

    /** Company slug -> is it a current or past sponsor (read from the companies collection). */
    private Map<String, Boolean> companySponsorMap() {
        Map<String, Boolean> map = new HashMap<>();
        RoqCollection companies = site.get().collections().get("companies");
        if (companies == null) return map;
        for (DocumentPage page : companies) {
            String slug = page.data().getString("slug");
            if (slug == null) continue;
            map.put(slug, truthy(page.data().getValue("isCurrentSponsor"))
                    || truthy(page.data().getValue("wasSponsor")));
        }
        return map;
    }

    private static boolean truthy(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(String.valueOf(value));
    }

    private static List<Slide> slides(JsonArray images) {
        List<Slide> out = new ArrayList<>();
        if (images == null) return out;
        for (Object o : images) {
            if (o instanceof JsonObject img && img.getString("src") != null) {
                out.add(new Slide(img.getString("src"), img.getString("alt")));
            }
        }
        return out;
    }

    private Iterable<DocumentPage> documents(String collectionId) {
        RoqCollection collection = site.get().collections().get(collectionId);
        return collection == null ? List.of() : collection;
    }
}
