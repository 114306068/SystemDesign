package tw.gigradar.web;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import tw.gigradar.model.Event;
import tw.gigradar.model.Performer;
import tw.gigradar.model.PerformerAlias;
import tw.gigradar.model.Venue;
import tw.gigradar.model.VenueSlot;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.model.enums.SlotStatus;

/**
 * 動態查詢條件（JPA Criteria）：使用者有填的欄位才加進 WHERE。
 */
final class EventSpecs {

    private EventSpecs() {}

    static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    /** LIKE '%關鍵字%'，並跳脫使用者輸入裡的 % 與 _ */
    static String contains(String s) {
        return "%" + s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    static Specification<Event> searchEvents(LocalDate from, LocalDate to, String district, Integer venueId,
                                             String performer, String genre, String q, EventSource sourceType) {
        return searchEvents(from, to, district, venueId, performer, null, genre, q, sourceType);
    }

    static Specification<Event> searchEvents(LocalDate from, LocalDate to, String district, Integer venueId,
                                             String performer, String category, String genre, String q,
                                             EventSource sourceType) {
        return (root, query, cb) -> {
            Join<Event, Venue> venue = root.join("venue");
            List<Predicate> where = new ArrayList<>();
            where.add(cb.greaterThanOrEqualTo(root.get("eventDate"), from));
            // 管理者隱藏的演出不出現在前台
            where.add(cb.or(cb.isNull(root.get("hidden")), cb.isFalse(root.get("hidden"))));
            if (to != null) where.add(cb.lessThanOrEqualTo(root.get("eventDate"), to));
            if (sourceType != null) where.add(cb.equal(root.get("sourceType"), sourceType));
            if (has(district)) where.add(cb.equal(venue.get("district"), district));
            if (venueId != null) where.add(cb.equal(venue.get("id"), venueId));
            if (has(category)) {
                if ("music".equalsIgnoreCase(category)) {
                    // 相容舊資料：尚未補填 category 但屬於音樂風格的場次一併納入
                    where.add(cb.or(
                            cb.equal(root.get("category"), "music"),
                            cb.and(cb.isNull(root.get("category")),
                                    root.get("genre").in("indie", "rock", "folk", "pop", "jazz", "electronic"))
                    ));
                } else {
                    where.add(cb.equal(root.get("category"), category));
                }
            }
            if (has(genre)) where.add(cb.equal(root.get("genre"), genre));
            if (has(q)) where.add(cb.like(root.get("title"), contains(q), '\\'));
            if (has(performer)) {
                Subquery<Integer> matched = query.subquery(Integer.class);
                Root<Performer> p = matched.from(Performer.class);
                Join<Performer, PerformerAlias> alias = p.join("aliases", JoinType.LEFT);
                String pattern = contains(performer);
                matched.select(p.get("id")).where(cb.or(
                        cb.like(p.get("name"), pattern, '\\'),
                        cb.like(alias.get("alias"), pattern, '\\')));
                where.add(root.join("performers").get("id").in(matched));
                query.distinct(true);
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }

    /** 3.2 可用空檔：只列 open、日期未過、且尚未超過申請時限的檔期。 */
    static Specification<VenueSlot> openSlots(LocalDate from, LocalDate to, String district, boolean coPerformanceOnly) {
        return (root, query, cb) -> {
            Join<VenueSlot, Venue> venue = root.join("venue");
            List<Predicate> where = new ArrayList<>();
            where.add(cb.equal(root.get("status"), SlotStatus.open));
            where.add(cb.greaterThanOrEqualTo(root.get("slotDate"), from));
            where.add(cb.or(
                    cb.isNull(root.get("applyDeadline")),
                    cb.greaterThanOrEqualTo(root.<LocalDateTime>get("applyDeadline"), LocalDateTime.now())));
            if (to != null) where.add(cb.lessThanOrEqualTo(root.get("slotDate"), to));
            if (has(district)) where.add(cb.equal(venue.get("district"), district));
            if (coPerformanceOnly) where.add(cb.isTrue(root.get("allowCoPerformance")));
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}