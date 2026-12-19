package studio.sunnyart.project;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * Owner-scoped access only (SEC-02): every query takes the owner id, so another user's
 * project is indistinguishable from a missing one. There is deliberately no unscoped finder.
 */
interface ProjectRepository extends Repository<Project, UUID> {

    Project save(Project project);

    Optional<Project> findByIdAndOwnerId(UUID id, UUID ownerId);

    Page<Project> findByOwnerIdOrderByUpdatedAtDescIdDesc(UUID ownerId, Pageable pageable);

    long deleteByIdAndOwnerId(UUID id, UUID ownerId);
}
