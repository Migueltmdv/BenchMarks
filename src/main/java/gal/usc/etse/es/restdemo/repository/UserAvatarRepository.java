package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.entity.UserAvatar;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAvatarRepository extends JpaRepository<UserAvatar, String> {
    @Modifying
    @Query(value = """
            insert into user_avatars(user_id, media_type, image_data) values (:userId, :mediaType, :image)
            on conflict (user_id) do update set media_type = excluded.media_type, image_data = excluded.image_data
            """, nativeQuery = true)
    void store(@Param("userId") String userId, @Param("mediaType") String mediaType, @Param("image") byte[] image);
}
