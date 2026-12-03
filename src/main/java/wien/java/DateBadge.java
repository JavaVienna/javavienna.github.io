package wien.java;

import io.quarkus.arc.Unremovable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Split an event's {@code dateDisplay} ("MMM d, yyyy 'at' HH:mm") into day / month / year parts
 * for the stacked date badge, accessed in Qute as {@code cdi:dateBadge.parts(ev.dateDisplay)}.
 *
 * <p>Build-time only, no exporter/DB change: the home list cards (home.json) carry only the
 * formatted {@code dateDisplay}, so this derives the parts from that string. (The speaker-page
 * badge uses the exporter's dedicated dateDay/dateMonth/dateYear fields; here the data is already
 * in context, so we parse it instead of re-exporting.) Returns null for a missing/unparseable
 * value so the template can fall back.
 */
@Named("dateBadge")
@ApplicationScoped
@Unremovable
public class DateBadge {

    public record Parts(String day, String month, String year) {
    }

    private static final DateTimeFormatter IN =
            DateTimeFormatter.ofPattern("MMM d, yyyy 'at' HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH_ABBR =
            DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH);

    public Parts parts(String dateDisplay) {
        if (dateDisplay == null || dateDisplay.isBlank()) return null;
        try {
            LocalDateTime dt = LocalDateTime.parse(dateDisplay, IN);
            return new Parts(
                    String.valueOf(dt.getDayOfMonth()),
                    MONTH_ABBR.format(dt).toUpperCase(Locale.ENGLISH),
                    String.valueOf(dt.getYear()));
        } catch (Exception e) {
            return null;
        }
    }
}
