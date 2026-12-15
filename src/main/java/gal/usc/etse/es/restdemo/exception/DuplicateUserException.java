package gal.usc.etse.es.restdemo.exception;

import gal.usc.etse.es.restdemo.model.entity.User;

/**
 * Ya existe un usuario con ese nombre de usuario (409). Guarda el usuario existente para que
 * ErrorController lo nombre en el mensaje; el mensaje de la excepción no llega al cliente.
 */
public class DuplicateUserException extends Exception {
    private final User user;

    public DuplicateUserException(User user) {
        super("User already exists!");
        this.user = user;
    }

    public User getUser() {
        return user;
    }
}
