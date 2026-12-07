package tw.gigradar.web;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tw.gigradar.model.Event;
import tw.gigradar.repository.EventRepository;

/**
 * 提供每場演出的「來源活動頁網址 (sourceUrl)」與「實際售票網站網址 (ticketUrl)」，
 * 供前端首頁卡片分別顯示來源連結與立即購票按鈕。
 */
@RestController
@RequestMapping("/api/events")
public class EventLinkController {

    private final EventRepository events;

    public EventLinkController(EventRepository events) {
        this.events = events;
    }

    public record EventLinkInfo(String sourceUrl, String ticketUrl) {}

    @GetMapping("/links")
    public Map<Integer, EventLinkInfo> getEventLinks() {
        Map<Integer, EventLinkInfo> map = new LinkedHashMap<>();
        for (Event ev : events.findAll()) {
            if (ev.getId() != null) {
                map.put(ev.getId(), new EventLinkInfo(ev.getSourceUrl(), ev.getTicketUrl()));
            }
        }
        return map;
    }
}