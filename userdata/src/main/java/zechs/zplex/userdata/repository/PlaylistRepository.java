package zechs.zplex.userdata.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import zechs.zplex.userdata.model.Playlist;

import java.util.Optional;

public interface PlaylistRepository extends JpaRepository<Playlist, Long> {

    Optional<Playlist> findByIdAndUsername(Long id, String username);

    long deleteByIdAndUsername(Long id, String username);
}
