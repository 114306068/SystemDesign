package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import java.time.LocalDate;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tw.gigradar.dto.EventOut;
import tw.gigradar.dto.PerformerOut;
import tw.gigradar.dto.PerformerProfileOut;
import tw.gigradar.dto.ProductOut;
import tw.gigradar.model.Performer;
import tw.gigradar.model.enums.FollowTarget;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.FollowRepository;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.ProductRepository;

/** 樂團／表演者／主辦方的公開個人頁，不用登入也能看。 */
@RestController
@RequestMapping("/api/performers/{performerId}")
public class PerformerProfileController {

    private static final int PAST_LIMIT = 12;

    private final PerformerRepository performers;
    private final EventRepository events;
    private final ProductRepository products;
    private final FollowRepository follows;

    public PerformerProfileController(PerformerRepository performers, EventRepository events,
                                      ProductRepository products, FollowRepository follows) {
        this.performers = performers;
        this.events = events;
        this.products = products;
        this.follows = follows;
    }

    @GetMapping("/profile")
    @Transactional(readOnly = true)
    @Operation(summary = "表演者／主辦方個人頁：介紹、社群連結、即將演出、過去演出、周邊商品")
    public PerformerProfileOut profile(@PathVariable int performerId) {
        Performer p = performers.findById(performerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到這個表演者"));
        LocalDate today = LocalDate.now();
        return new PerformerProfileOut(
                PerformerOut.from(p),
                p.isClaimApproved(),
                follows.countByTargetTypeAndPerformerId(FollowTarget.performer, p.getId()),
                events.findUpcomingByPerformer(p.getId(), today).stream()
                        .filter(e -> !e.isHidden()).map(EventOut::from).toList(),
                events.findPastByPerformer(p.getId(), today, PageRequest.of(0, PAST_LIMIT)).stream()
                        .filter(e -> !e.isHidden()).map(EventOut::from).toList(),
                products.findByPerformerIdAndActiveTrueOrderByIdAsc(p.getId()).stream().map(ProductOut::from).toList());
    }
}
