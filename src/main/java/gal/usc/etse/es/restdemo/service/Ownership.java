package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.model.entity.User;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Regla común a bancos, valoraciones y fotos: solo su dueño puede modificarlos, salvo que quien llama
 * tenga el permiso para gestionar los de cualquiera ({@code admin}, que el controlador obtiene de
 * permisos como 'benches:update'). Un recurso sin dueño (cuenta borrada) solo lo toca un administrador.
 * <p>
 * Se comprueba en el servicio, con la entidad ya cargada y bloqueada, y no solo en el {@code @PreAuthorize}:
 * así vale igual para REST y para MCP, y no hay carrera entre comprobar y escribir.
 */
final class Ownership {
    private Ownership() { }

    static void require(@Nullable User owner, String userId, boolean admin, String message) {
        if (!admin && (owner == null || !userId.equals(owner.getUserID()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }
}
