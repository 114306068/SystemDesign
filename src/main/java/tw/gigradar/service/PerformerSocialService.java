package tw.gigradar.service;

import static tw.gigradar.service.Errors.notFound;

import java.util.Comparator;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tw.gigradar.dto.PerformerOut;
import tw.gigradar.dto.PerformerSocialDtos.CommentOut;
import tw.gigradar.dto.PerformerSocialDtos.DirectoryEntry;
import tw.gigradar.dto.PerformerSocialDtos.PostOut;
import tw.gigradar.dto.PerformerSocialDtos.Profile;
import tw.gigradar.model.Performer;
import tw.gigradar.model.PerformerPost;
import tw.gigradar.model.PerformerPostComment;
import tw.gigradar.model.PerformerPostLike;
import tw.gigradar.model.User;
import tw.gigradar.model.enums.FollowTarget;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.FollowRepository;
import tw.gigradar.repository.PerformerPostCommentRepository;
import tw.gigradar.repository.PerformerPostLikeRepository;
import tw.gigradar.repository.PerformerPostRepository;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.security.AppUserDetails;

@Service
@Transactional
public class PerformerSocialService {

    private final PerformerRepository performers;
    private final FollowRepository follows;
    private final PerformerPostRepository posts;
    private final PerformerPostLikeRepository likes;
    private final PerformerPostCommentRepository comments;
    private final UserRepository users;

    public PerformerSocialService(PerformerRepository performers, FollowRepository follows,
                                  PerformerPostRepository posts, PerformerPostLikeRepository likes,
                                  PerformerPostCommentRepository comments, UserRepository users) {
        this.performers = performers;
        this.follows = follows;
        this.posts = posts;
        this.likes = likes;
        this.comments = comments;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<DirectoryEntry> directory(AppUserDetails viewer) {
        return performers.findAllByOrderByNameAsc().stream()
                .map(performer -> new DirectoryEntry(
                        PerformerOut.from(performer),
                        performer.getUser() != null,
                        follows.countByTargetTypeAndPerformerId(FollowTarget.performer, performer.getId()),
                        isFollowing(viewer, performer.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public Profile profile(Integer performerId, AppUserDetails viewer) {
        Performer performer = requirePublicProfile(performerId);
        boolean owner = viewer != null && performer.getUser().getId().equals(viewer.getId());
        return new Profile(
                PerformerOut.from(performer),
                follows.countByTargetTypeAndPerformerId(FollowTarget.performer, performerId),
                isFollowing(viewer, performerId),
                owner,
                viewer != null && viewer.getRole() == UserRole.audience && !owner);
    }

    @Transactional(readOnly = true)
    public List<PostOut> posts(Integer performerId, AppUserDetails viewer) {
        Performer performer = requirePublicProfile(performerId);
        return posts.findTop30ByPerformerIdOrderByCreatedAtDescIdDesc(performer.getId()).stream()
                .map(post -> toPostOut(post, viewer))
                .toList();
    }

    public PostOut createPost(AppUserDetails me, String content) {
        Performer performer = requireOwnedPerformer(me);
        PerformerPost post = posts.save(new PerformerPost(performer, content.strip()));
        return toPostOut(post, me);
    }

    public void deletePost(AppUserDetails me, Integer postId) {
        Performer performer = requireOwnedPerformer(me);
        PerformerPost post = posts.findByIdAndPerformerId(postId, performer.getId())
                .orElseThrow(() -> notFound("找不到這則表演者動態"));
        posts.delete(post);
    }

    public void likePost(AppUserDetails me, Integer postId) {
        requireAudience(me);
        PerformerPost post = requirePublicPost(postId);
        if (likes.existsByPostIdAndUserId(postId, me.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已經按過讚了");
        }
        User user = users.getReferenceById(me.getId());
        likes.save(new PerformerPostLike(post, user));
    }

    public void unlikePost(AppUserDetails me, Integer postId) {
        requireAudience(me);
        likes.findByPostIdAndUserId(postId, me.getId()).ifPresent(likes::delete);
    }

    public CommentOut addComment(AppUserDetails me, Integer postId, String content) {
        requireAudience(me);
        PerformerPost post = requirePublicPost(postId);
        User user = users.getReferenceById(me.getId());
        return toCommentOut(comments.save(new PerformerPostComment(post, user, content.strip())), me);
    }

    public void deleteComment(AppUserDetails me, Integer postId, Integer commentId) {
        if (me == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入");
        }
        PerformerPostComment comment = comments.findByIdAndPostId(commentId, postId)
                .orElseThrow(() -> notFound("找不到這則留言"));
        if (!comment.getUser().getId().equals(me.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只能刪除自己的留言");
        }
        comments.delete(comment);
    }

    private Performer requirePublicProfile(Integer performerId) {
        return performers.findById(performerId)
                .filter(performer -> performer.getUser() != null)
                .orElseThrow(() -> notFound("找不到這個表演者檔案"));
    }

    private Performer requireOwnedPerformer(AppUserDetails me) {
        return performers.findByUserId(me.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "請先到「帳號設定」建立你的公開檔案"));
    }

    private PerformerPost requirePublicPost(Integer postId) {
        PerformerPost post = posts.findById(postId).orElseThrow(() -> notFound("找不到這則表演者動態"));
        if (post.getPerformer().getUser() == null) {
            throw notFound("找不到這則表演者動態");
        }
        return post;
    }

    private PostOut toPostOut(PerformerPost post, AppUserDetails viewer) {
        List<CommentOut> recentComments = comments.findTop20ByPostIdOrderByCreatedAtDescIdDesc(post.getId()).stream()
                .sorted(Comparator.comparing(PerformerPostComment::getCreatedAt)
                        .thenComparing(PerformerPostComment::getId))
                .map(comment -> toCommentOut(comment, viewer))
                .toList();
        return new PostOut(
                post.getId(),
                post.getContent(),
                post.getCreatedAt(),
                likes.countByPostId(post.getId()),
                comments.countByPostId(post.getId()),
                viewer != null && likes.existsByPostIdAndUserId(post.getId(), viewer.getId()),
                recentComments);
    }

    private static CommentOut toCommentOut(PerformerPostComment comment, AppUserDetails viewer) {
        return new CommentOut(
                comment.getId(),
                comment.getUser().getId(),
                comment.getUser().getDisplayName(),
                comment.getContent(),
                comment.getCreatedAt(),
                viewer != null && comment.getUser().getId().equals(viewer.getId()));
    }

    private boolean isFollowing(AppUserDetails viewer, Integer performerId) {
        return viewer != null && follows.existsByUserIdAndTargetTypeAndPerformerId(
                viewer.getId(), FollowTarget.performer, performerId);
    }

    private static void requireAudience(AppUserDetails me) {
        if (me == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入");
        }
        if (me.getRole() != UserRole.audience) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有觀眾帳號可以按讚或留言");
        }
    }
}
