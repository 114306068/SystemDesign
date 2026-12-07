package tw.gigradar.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import tw.gigradar.model.Event;

/** promoted：表演者有買付費曝光（5.2），查詢結果會排在最前面並標示「推廣」。 */
public record EventOut(Integer id, String title, LocalDate eventDate, LocalTime startTime,
                       String category, String genre, String description, String ticketUrl,
                       String sourceType, String sourceUrl, LocalDateTime updatedAt,
                       VenueOut venue, List<PerformerOut> performers, boolean promoted) {

    public static EventOut from(Event e) {
        return from(e, false);
    }

    public static EventOut from(Event e, boolean promoted) {
        String category = e.getCategory();
        if (category == null && e.getGenre() != null) {
            category = switch (e.getGenre().toLowerCase()) {
                case "standup", "manzai", "improv", "comedy" -> "comedy";
                default -> "music";
            };
        }
        return new EventOut(e.getId(), e.getTitle(), e.getEventDate(), e.getStartTime(),
                category, e.getGenre(), e.getDescription(), e.getTicketUrl(),
                e.getSourceType().name(), e.getSourceUrl(), e.getUpdatedAt(),
                VenueOut.from(e.getVenue()), e.getPerformers().stream().map(PerformerOut::from).toList(), promoted);
    }
}