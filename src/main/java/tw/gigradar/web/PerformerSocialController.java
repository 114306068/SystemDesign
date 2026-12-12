package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tw.gigradar.dto.PerformerSocialDtos.CommentOut;
import tw.gigradar.dto.PerformerSocialDtos.CommentRequest;
import tw.gigradar.dto.PerformerSocialDtos.PostOut;
import tw.gigradar.dto.PerformerSocialDtos.PostRequest;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.PerformerSocialService;

@RestController
@RequestMapping("/api")
@Tag(name = "表演者社群")
public class PerformerSocialController {

    private final PerformerSocialService social;

    public PerformerSocialController(PerformerSocialService social) {
        this.social = social;
    }

    @GetMapping("/performers/{performerId}/posts")
    @Operation(summary = "取得公開表演者的近期動態與留言")
    public List<PostOut> posts(@PathVariable int performerId,
                               @AuthenticationPrincipal AppUserDetails me) {
        return social.posts(performerId, me);
    }

    @PostMapping("/me/performer/posts")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "發布自己的表演者動態")
    public PostOut createPost(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody PostRequest req) {
        return social.createPost(me, req.content());
    }

    @DeleteMapping("/me/performer/posts/{postId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "刪除自己發布的動態")
    public void deletePost(@AuthenticationPrincipal AppUserDetails me, @PathVariable int postId) {
        social.deletePost(me, postId);
    }

    @PostMapping("/performer-posts/{postId}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "觀眾對表演者動態按讚")
    public void likePost(@AuthenticationPrincipal AppUserDetails me, @PathVariable int postId) {
        social.likePost(me, postId);
    }

    @DeleteMapping("/performer-posts/{postId}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "觀眾取消動態讚")
    public void unlikePost(@AuthenticationPrincipal AppUserDetails me, @PathVariable int postId) {
        social.unlikePost(me, postId);
    }

    @PostMapping("/performer-posts/{postId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "觀眾留言")
    public CommentOut addComment(@AuthenticationPrincipal AppUserDetails me, @PathVariable int postId,
                                 @Valid @RequestBody CommentRequest req) {
        return social.addComment(me, postId, req.content());
    }

    @DeleteMapping("/performer-posts/{postId}/comments/{commentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "刪除自己的留言")
    public void deleteComment(@AuthenticationPrincipal AppUserDetails me, @PathVariable int postId,
                              @PathVariable int commentId) {
        social.deleteComment(me, postId, commentId);
    }
}
