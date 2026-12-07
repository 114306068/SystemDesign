package tw.gigradar.service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.Event;
import tw.gigradar.model.Performer;
import tw.gigradar.model.PerformerAlias;
import tw.gigradar.model.Venue;
import tw.gigradar.model.VenueAlias;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.PerformerAliasRepository;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.VenueAliasRepository;
import tw.gigradar.repository.VenueRepository;

/** 1.3 比對並寫入演出：去重與名稱比對。爬蟲與表演者上架都共用這裡。 */
@Service
@Transactional
public class DedupService {

    private final PerformerRepository performers;
    private final PerformerAliasRepository performerAliases;
    private final VenueRepository venues;
    private final VenueAliasRepository venueAliases;
    private final EventRepository events;

    public DedupService(PerformerRepository performers, PerformerAliasRepository performerAliases,
                        VenueRepository venues, VenueAliasRepository venueAliases, EventRepository events) {
        this.performers = performers;
        this.performerAliases = performerAliases;
        this.venues = venues;
        this.venueAliases = venueAliases;
        this.events = events;
    }

    /** 先比本名再比別名（都先正規化）。 */
    public Optional<Performer> findPerformer(String rawName) {
        String key = NameNormalizer.normalize(rawName);
        for (Performer p : performers.findAll()) {
            if (NameNormalizer.normalize(p.getName()).equals(key)) return Optional.of(p);
        }
        for (PerformerAlias a : performerAliases.findAll()) {
            if (NameNormalizer.normalize(a.getAlias()).equals(key)) return Optional.of(a.getPerformer());
        }
        return Optional.empty();
    }

    public Performer findOrCreatePerformer(String rawName, String genre) {
        return findOrCreatePerformer(rawName, null, genre);
    }

    /** 找不到就新建表演者；若既有的表演者尚未設定類型或風格則自動補上。 */
    public Performer findOrCreatePerformer(String rawName, String category, String genre) {
        Optional<Performer> found = findPerformer(rawName);
        if (found.isPresent()) {
            Performer p = found.get();
            boolean changed = false;
            if (p.getCategory() == null && category != null) {
                p.setCategory(category);
                changed = true;
            }
            if (p.getGenre() == null && genre != null) {
                p.setGenre(genre);
                changed = true;
            }
            return changed ? performers.save(p) : p;
        }
        return performers.saveAndFlush(new Performer(rawName.strip(), category, genre));
    }

    public Optional<Venue> findVenue(String rawName) {
        String key = NameNormalizer.normalize(rawName);
        for (Venue v : venues.findAll()) {
            if (NameNormalizer.normalize(v.getName()).equals(key)) return Optional.of(v);
        }
        for (VenueAlias a : venueAliases.findAll()) {
            if (NameNormalizer.normalize(a.getAlias()).equals(key)) return Optional.of(a.getVenue());
        }
        return Optional.empty();
    }

    public Optional<Event> findDuplicateEvent(Integer venueId, LocalDate eventDate, LocalTime startTime) {
        List<Event> candidates = events.findByVenueIdAndEventDate(venueId, eventDate);
        if (startTime != null) {
            Optional<Event> exact = candidates.stream().filter(e -> startTime.equals(e.getStartTime())).findFirst();
            if (exact.isPresent()) return exact;
            List<Event> untimed = candidates.stream().filter(e -> e.getStartTime() == null).toList();
            return untimed.size() == 1 ? Optional.of(untimed.get(0)) : Optional.empty();
        }
        return candidates.size() == 1 ? Optional.of(candidates.get(0)) : Optional.empty();
    }
}