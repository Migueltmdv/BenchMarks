package gal.usc.etse.es.restdemo.model.entity;

import jakarta.persistence.*;

/**
 * Foto de perfil de un usuario (tabla 'user_avatars'), con la misma clave que el usuario (@MapsId).
 * Va en una tabla aparte para que cargar un User nunca traiga la imagen. Se escribe con UserAvatarRepository.store.
 */
@Entity
@Table(name = "user_avatars")
public class UserAvatar {
    @Id
    @Column(name = "user_id")
    private String userId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "media_type", nullable = false)
    private String mediaType;

    @Column(name = "image_data", columnDefinition = "bytea", nullable = false)
    private byte[] image;

    protected UserAvatar() { }

    public String getMediaType() { return mediaType; }
    public byte[] getImage() { return image; }
}
