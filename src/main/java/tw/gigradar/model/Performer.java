package tw.gigradar.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.CreationTimestamp;

/** D1 表演者（樂團 / 喜劇演員）。爬蟲建立時 user 為空，表演者註冊後可申請認領，管理者核准後才生效（一個帳號只能認領一團）。 */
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

    /** 個人頁顯示的身分：band 樂團、solo 個人表演者、organizer 主辦單位；舊資料為空，當作表演者。 */
    @Column(length = 20)
    private String profileType;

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

    // ---- 認領審核：認領現有表演者要管理者核准；舊資料欄位是空的，有 user 就當作已核准 ----
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private tw.gigradar.model.enums.ClaimStatus claimStatus;

    @Column(length = 500)
    private String claimNote;

    @Column(length = 255)
    private String claimProofOriginalName;

    @Column(length = 512)
    private String claimProofStoragePath;

    private LocalDateTime claimProofSubmittedAt;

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
    public String getProfileType() { return profileType; }
    public void setProfileType(String profileType) { this.profileType = profileType; }
    public void setBio(String bio) { this.bio = bio; }
    public String getSocialUrl() { return socialUrl; }
    public void setSocialUrl(String socialUrl) { this.socialUrl = socialUrl; }
    public List<String> getSocialLinks() { return socialLinks; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public List<PerformerAlias> getAliases() { return aliases; }

    /** 目前的認領狀態：沒有帳號 = 未認領；舊資料沒記錄狀態但有帳號 = 已核准。 */
    public tw.gigradar.model.enums.ClaimStatus effectiveClaimStatus() {
        if (user == null) return tw.gigradar.model.enums.ClaimStatus.unclaimed;
        return claimStatus == null ? tw.gigradar.model.enums.ClaimStatus.approved : claimStatus;
    }

    public boolean isClaimApproved() {
        return effectiveClaimStatus() == tw.gigradar.model.enums.ClaimStatus.approved;
    }

    /** 放掉認領：帳號解除綁定，證明文件紀錄一起清掉。 */
    public void releaseClaim() {
        user = null;
        claimStatus = null;
        claimNote = null;
        claimProofOriginalName = null;
        claimProofStoragePath = null;
        claimProofSubmittedAt = null;
    }

    public tw.gigradar.model.enums.ClaimStatus getClaimStatus() { return claimStatus; }
    public void setClaimStatus(tw.gigradar.model.enums.ClaimStatus claimStatus) { this.claimStatus = claimStatus; }
    public String getClaimNote() { return claimNote; }
    public void setClaimNote(String claimNote) { this.claimNote = claimNote; }
    public String getClaimProofOriginalName() { return claimProofOriginalName; }
    public void setClaimProofOriginalName(String v) { this.claimProofOriginalName = v; }
    public String getClaimProofStoragePath() { return claimProofStoragePath; }
    public void setClaimProofStoragePath(String v) { this.claimProofStoragePath = v; }
    public LocalDateTime getClaimProofSubmittedAt() { return claimProofSubmittedAt; }
    public void setClaimProofSubmittedAt(LocalDateTime v) { this.claimProofSubmittedAt = v; }
}