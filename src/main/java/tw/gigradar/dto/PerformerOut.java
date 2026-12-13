package tw.gigradar.dto;

import java.util.List;
import tw.gigradar.model.Performer;

public record PerformerOut(Integer id, String name, String genre, String socialUrl, String bio, List<String> socialLinks,
                           String profileType) {

    public static PerformerOut from(Performer p) {
        List<String> links = p.getSocialLinks().isEmpty() && p.getSocialUrl() != null
                ? List.of(p.getSocialUrl())
                : List.copyOf(p.getSocialLinks());
        return new PerformerOut(p.getId(), p.getName(), p.getGenre(),
                p.getSocialUrl() == null && !links.isEmpty() ? links.get(0) : p.getSocialUrl(), p.getBio(), links,
                p.getProfileType());
    }
}
