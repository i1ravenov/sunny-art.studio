package studio.sunnyart.project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;
import studio.sunnyart.common.Ids;

/** A research project owned by one user. */
@Entity
@Table(name = "project", schema = "app")
public class Project implements Persistable<UUID> {

    public static final int TITLE_MAX = 200;
    public static final int DESCRIPTION_MAX = 5000;

    @Id
    private UUID id;

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(nullable = false, length = TITLE_MAX)
    private String title;

    @Column(length = DESCRIPTION_MAX)
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Transient
    private boolean isNew;

    protected Project() {
    }

    Project(UUID ownerId, String title, String description, Instant now) {
        this.id = Ids.newId();
        this.ownerId = ownerId;
        this.title = title;
        this.description = description;
        this.createdAt = now;
        this.updatedAt = now;
        this.isNew = true;
    }

    void update(String newTitle, String newDescription, Instant now) {
        this.title = newTitle;
        this.description = newDescription;
        this.updatedAt = now;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
