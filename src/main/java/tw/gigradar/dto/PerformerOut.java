package tw.gigradar.dto;

import java.util.List;
import tw.gigradar.model.Performer;

public record PerformerOut(Integer id, String name, String genre, String socialUrl, String bio,
                           String avatarUrl, String coverUrl, List<String> socialLinks) {

    public static PerformerOut from(Performer p) {
        List<String> links = p.getSocialLinks().isEmpty() && p.getSocialUrl() != null
                ? List.of(p.getSocialUrl())
                : List.copyOf(p.getSocialLinks());
        return new PerformerOut(p.getId(), p.getName(), p.getGenre(),
                p.getSocialUrl() == null && !links.isEmpty() ? links.get(0) : p.getSocialUrl(),
                p.getBio(), p.getAvatarUrl(), p.getCoverUrl(), links);
    }
}
