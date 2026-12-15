package tw.gigradar.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import tw.gigradar.model.enums.UserRole;

/**
 * D1 會員帳號：觀眾、表演者、場地方、平台管理者共用一張表。
 * 一個帳號可以有多個身分（roles，存在 user_roles 表），role 是「目前使用中的身分」，
 * 權限檢查都看 role；切換身分只能切到自己擁有的身分。
 * email 存成小寫，登入時不分大小寫；密碼只存雜湊值（見 service.PasswordHasher）。
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Column(nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false, length = 100)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = true)
    private UserRole role = UserRole.audience;

    /** 這個帳號擁有的所有身分。舊資料可能是空的，getRoles() 會把目前的 role 算進去。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "role"}))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private Set<UserRole> roles = new HashSet<>();

    /** 聯絡電話（選填） */
    @Column(length = 20)
    private String phone;

    /** 所在地區，例：大安區（選填，之後可用來推薦附近演出） */
    @Column(length = 20)
    private String district;

    /** 喜好音樂風格（選填） */
    @Column(length = 50)
    private String favoriteGenre;

    @Column(nullable = true)
    private Boolean emailVerified = true;

    @Column(length = 64)
    private String emailVerificationToken;

    private LocalDateTime emailVerificationExpiry;

    /** 忘記密碼：只存重設連結的 SHA-256 雜湊，資料庫外洩也拿不到可用的連結 */
    @Column(length = 64)
    private String passwordResetTokenHash;

    private LocalDateTime passwordResetExpiry;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    protected User() {}

    public User(String email, String displayName, UserRole role, String passwordHash) {
        this.email = email;
        this.displayName = displayName;
        this.role = role;
        this.roles.add(role);
        this.passwordHash = passwordHash;
    }

    public Integer getId() { return id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public UserRole getRole() { return role; }
    public void setRole(UserRole role) {
        this.role = role;
        this.roles.add(role);
    }

    /** 擁有的所有身分（依 audience、performer、venue、admin 的順序）。 */
    public Set<UserRole> getRoles() {
        Set<UserRole> all = EnumSet.noneOf(UserRole.class);
        all.addAll(roles);
        if (role != null) all.add(role);
        return all;
    }

    public boolean hasRole(UserRole r) { return getRoles().contains(r); }

    /** 加開身分（不會切換過去）。 */
    public void addRole(UserRole r) {
        if (role != null) roles.add(role); // 舊資料補上目前的身分
        roles.add(r);
    }

    /** 切換目前使用中的身分；只能切到已擁有的身分。 */
    public void switchRole(UserRole r) {
        if (!hasRole(r)) throw new IllegalArgumentException("not owned: " + r);
        setRole(r);
    }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public String getFavoriteGenre() { return favoriteGenre; }
    public void setFavoriteGenre(String favoriteGenre) { this.favoriteGenre = favoriteGenre; }
    public boolean isEmailVerified() { return emailVerified == null || emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
    public String getEmailVerificationToken() { return emailVerificationToken; }
    public void setEmailVerificationToken(String emailVerificationToken) { this.emailVerificationToken = emailVerificationToken; }
    public LocalDateTime getEmailVerificationExpiry() { return emailVerificationExpiry; }
    public void setEmailVerificationExpiry(LocalDateTime emailVerificationExpiry) { this.emailVerificationExpiry = emailVerificationExpiry; }
    public String getPasswordResetTokenHash() { return passwordResetTokenHash; }
    public void setPasswordResetTokenHash(String passwordResetTokenHash) { this.passwordResetTokenHash = passwordResetTokenHash; }
    public LocalDateTime getPasswordResetExpiry() { return passwordResetExpiry; }
    public void setPasswordResetExpiry(LocalDateTime passwordResetExpiry) { this.passwordResetExpiry = passwordResetExpiry; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
