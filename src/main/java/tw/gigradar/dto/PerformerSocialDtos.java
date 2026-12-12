package tw.gigradar.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public final class PerformerSocialDtos {
    private PerformerSocialDtos() {}

    public record DirectoryEntry(PerformerOut performer, boolean profileEnabled, long followerCount, boolean following) {}

    public record Profile(PerformerOut performer, long followerCount, boolean following, boolean owner,
                          boolean canInteract) {}

    public record PostRequest(@NotBlank(message = "請輸入動態內容") @Size(max = 2000, message = "動態最多 2000 字")
                              String content) {}

    public record CommentRequest(@NotBlank(message = "請輸入留言") @Size(max = 1000, message = "留言最多 1000 字")
                                 String content) {}

    public record CommentOut(Integer id, Integer userId, String displayName, String content,
                             LocalDateTime createdAt, boolean mine) {}

    public record PostOut(Integer id, String content, LocalDateTime createdAt, long likeCount, long commentCount,
                          boolean liked, List<CommentOut> comments) {}
}
