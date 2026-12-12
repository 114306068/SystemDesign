package tw.gigradar.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.CreationTimestamp;

/** D1 表演者（樂團 / 喜劇演員）。爬蟲建立的資料沒有帳號；表演者可另建自己的公開資料（一個帳號最多一團）。 */
@Entity
@Table(name = "performers", indexes = @Index(name = "ix_performers_genre", columnList = "genre"))
public class Performer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", unique = true)
    private User user;

    @Column(nullable = false, unique = true, length = 150)
    private String name;

    @Column(length = 50)
    private String category;

    @Column(length = 50)
    private String genre;

    @Column(columnDefinition = "text")
    private String bio;

    @Column(length = 500)
    private String avatarUrl;

    @Column(length = 500)
    private String coverUrl;

    @Column(length = 500)
    private String socialUrl;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "performer_social_links", joinColumns = @JoinColumn(name = "performer_id"))
    @OrderColumn(name = "link_order")
    @Column(name = "social_url", nullable = false, length = 500)
    private List<String> socialLinks = new ArrayList<>();

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @OneToMany(mappedBy = "performer", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PerformerAlias> aliases = new ArrayList<>();

    protected Performer() {}

    public Performer(String name, String genre) {
        this.name = name;
        this.genre = genre;
    }

    public Performer(String name, String category, String genre) {
        this.name = name;
        this.category = category;
        this.genre = genre;
    }

    /** 加一個別名（中英文、縮寫），爬蟲比對名稱時用。 */
    public Performer addAlias(String alias) {
        aliases.add(new PerformerAlias(this, alias));
        return this;
    }

    public Integer getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getGenre() { return genre; }
    public void setGenre(String genre) { this.genre = genre; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getCoverUrl() { return coverUrl; }
    public void setCoverUrl(String coverUrl) { this.coverUrl = coverUrl; }
    public String getSocialUrl() { return socialUrl; }
    public void setSocialUrl(String socialUrl) { this.socialUrl = socialUrl; }
    public List<String> getSocialLinks() { return socialLinks; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public List<PerformerAlias> getAliases() { return aliases; }
}