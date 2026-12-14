package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.configuration.CacheConfiguration;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.DuplicateUserException;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.model.entity.Role;
import gal.usc.etse.es.restdemo.repository.BenchListRepository;
import gal.usc.etse.es.restdemo.repository.BenchLikeRepository;
import gal.usc.etse.es.restdemo.repository.UserAvatarRepository;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.restdemo.repository.PhotoRepository;
import gal.usc.etse.es.restdemo.repository.RefreshTokenRepository;
import gal.usc.etse.es.restdemo.repository.RoleRepository;
import gal.usc.etse.es.restdemo.repository.UserRepository;
import gal.usc.etse.es.restdemo.repository.ValoracionRepository;
import gal.usc.etse.es.utils.patch.JsonPatch;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lógica de negocio de usuarios.
 * Implementa UserDetailsService para que Spring Security pueda cargar
 * usuarios en el login. Gestiona alta, edición (PUT y JSON Patch), borrado
 * y los bancos favoritos del usuario autenticado.
 */
@Service
@NullMarked
public class UserService implements UserDetailsService {
    @PersistenceContext
    private EntityManager entityManager;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final BenchRepository benchRepository;
    private final BenchListRepository lists;
    private final BenchLikeRepository likes;
    private final UserAvatarRepository avatars;
    private final ValoracionRepository reviews;
    private final PhotoRepository photos;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JsonMapper mapper;
    private final Validator validator;

    @Autowired
    public UserService(UserRepository userRepository, RoleRepository roleRepository, BenchRepository benchRepository,
                       BenchListRepository lists, BenchLikeRepository likes, UserAvatarRepository avatars,
                       ValoracionRepository reviews, PhotoRepository photos, RefreshTokenRepository refreshTokens,
                       PasswordEncoder passwordEncoder, JsonMapper mapper, Validator validator) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.benchRepository = benchRepository;
        this.lists = lists;
        this.likes = likes;
        this.avatars = avatars;
        this.reviews = reviews;
        this.photos = photos;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.mapper = mapper;
        this.validator = validator;
    }

    // Punto de entrada de Spring Security para el login: usuario por userID.
    @Override
    public gal.usc.etse.es.restdemo.model.entity.User loadUserByUsername(String username) throws UsernameNotFoundException {
        return userRepository.findByUserID(username).orElseThrow(() -> new UsernameNotFoundException(username));
    }

    // El listado no expone la fecha de nacimiento ni otros datos privados.
    @Transactional(readOnly = true)
    public Page<UserSummary> get(PageRequest page) {
        return userRepository.findSummaries(page);
    }

    public User get(String userID){
        return User.from(loadUserByUsername(userID));
    }

    // Registro: comprueba duplicado, codifica la contraseña y asigna rol USER.
    @Transactional
    public User create(User user) throws DuplicateUserException {
        requireAvailableUserId(user.userID());
        var account = newRegisteredUser(user);
        insertAccount(account);
        return User.from(account);
    }

    @Transactional(readOnly = true)
    public Optional<String> findByGoogleSubject(String subject) {
        return userRepository.findByGoogleSubject(subject).map(account -> account.getUserID());
    }

    @Transactional
    public void registerGoogleUser(String userId, String subject) throws DuplicateUserException {
        requireAvailableUserId(userId);
        var account = newRegisteredUser(new User(userId, null, null, null, null, null, null, UUID.randomUUID().toString(), null, null));
        account.setGoogleSubject(subject);
        insertAccount(account);
    }

    private void insertAccount(gal.usc.etse.es.restdemo.model.entity.User account) {
        // El alta debe insertar incluso si otra petición reserva el ID tras la comprobación.
        entityManager.persist(account);
    }

    @Transactional
    public void linkGoogleUser(String userId, String subject) {
        userRepository.lockByUserID(userId).orElseThrow(() -> new UsernameNotFoundException(userId));
        var account = loadUserByUsername(userId);
        if (subject.equals(account.getGoogleSubject())) return;
        if (account.getGoogleSubject() != null || findByGoogleSubject(subject).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A conta de Google xa está vinculada ou xa tes outra vinculada");
        }
        account.setGoogleSubject(subject);
    }

    private void requireAvailableUserId(String userId) throws DuplicateUserException {
        var dbUser = userRepository.findByUserID(userId);
        if (dbUser.isPresent()) {
            throw new DuplicateUserException(dbUser.get());
        }
    }

    private gal.usc.etse.es.restdemo.model.entity.User newRegisteredUser(User user) {
        Role userRole = roleRepository.findByRolename("USER");

        gal.usc.etse.es.restdemo.model.entity.User entity = gal.usc.etse.es.restdemo.model.entity.User.from(user, passwordEncoder);
        if (entity.getRoles() == null) entity.setRoles(new java.util.HashSet<>());
        if (userRole != null) entity.addRole(userRole);

        return entity;
    }

    // PUT: solo sobrescribe los campos que llegan con valor.
    @Transactional
    public User update(String userID, User changes) {
        gal.usc.etse.es.restdemo.model.entity.User db = loadUserByUsername(userID);
        if (changes.name() != null) db.setName(changes.name());
        if (changes.lastName() != null) db.setLastName(changes.lastName());
        if (changes.nickname() != null) db.setNickname(changes.nickname());
        if (changes.birthday() != null) db.setBirthday(changes.birthday());
        if (changes.location() != null) db.setLocation(changes.location());
        if (changes.description() != null) setDescription(db, changes.description());

        boolean passwordChanged = false;
        if (changes.password() != null && !changes.password().isBlank()) {
            requireCurrentPassword(db, changes.currentPassword());
            db.setPassword(passwordEncoder.encode(changes.password()));
            passwordChanged = true;
        }

        User updated = User.from(userRepository.save(db));
        if (passwordChanged) refreshTokens.deleteAllByUser(userID);
        return updated;
    }

    // PATCH: aplica JSON Patch sobre el DTO y conserva el userID original.
    // El documento que se parchea no incluye el hash de la contraseña ni los roles
    // (así un 'test' no puede sondear el hash): una contraseña presente es nueva.
    @Transactional
    public User update(String userID, List<JsonPatchOperation> changes) throws UsernameNotFoundException {
        User user = get(userID);
        // Documento explícito: los dos campos de contraseña son WRITE_ONLY y no
        // se serializan, pero deben existir para que un 'replace' sobre ellos
        // funcione y para que el hash actual nunca forme parte del parcheado.
        ObjectNode document = mapper.createObjectNode();
        document.put("userID", user.userID());
        document.put("name", user.name());
        document.put("lastName", user.lastName());
        document.put("nickname", user.nickname());
        document.put("birthday", user.birthday() == null ? null : user.birthday().toString());
        document.put("location", user.location());
        document.put("description", user.description());
        document.putNull("password");
        document.putNull("currentPassword");

        JsonNode patched = JsonPatch.apply(changes, document);
        User updated = mapper.convertValue(patched, User.class);
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        gal.usc.etse.es.restdemo.model.entity.User db = loadUserByUsername(userID);

        boolean passwordChanged = false;
        if (updated.password() != null && !updated.password().isBlank()) {
            requireCurrentPassword(db, updated.currentPassword());
            db.setPassword(passwordEncoder.encode(updated.password()));
            passwordChanged = true;
        }
        if (updated.name() != null) db.setName(updated.name());
        if (updated.lastName() != null) db.setLastName(updated.lastName());
        if (updated.nickname() != null) db.setNickname(updated.nickname());
        if (updated.birthday() != null) db.setBirthday(updated.birthday());
        if (updated.location() != null) db.setLocation(updated.location());
        setDescription(db, updated.description());

        User saved = User.from(userRepository.save(db));
        if (passwordChanged) refreshTokens.deleteAllByUser(userID);
        return saved;
    }

    // Cambiar la contraseña exige conocer la actual: así una sesión robada no
    // puede fijar una contraseña nueva sin el secreto original.
    private void requireCurrentPassword(gal.usc.etse.es.restdemo.model.entity.User db, @Nullable String currentPassword) {
        if (db.getPassword() == null || currentPassword == null || currentPassword.isBlank()
                || !passwordEncoder.matches(currentPassword, db.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O contrasinal actual non é correcto");
        }
    }

    private void setDescription(gal.usc.etse.es.restdemo.model.entity.User user, @Nullable String description) {
        String value = description == null ? "" : description.strip();
        if (value.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A descrición admite ata 500 caracteres");
        }
        user.setDescription(value.isEmpty() ? null : value);
    }

    // Borrado de cuenta: se eliminan sus listas, likes, valoraciones, foto de perfil
    // y sesiones; sus bancos y fotos se conservan sin propietario.
    @Transactional
    @CacheEvict(cacheNames = {CacheConfiguration.BENCH_DETAILS, CacheConfiguration.BENCH_CATALOG}, allEntries = true)
    public void delete(String userID) {
        userRepository.findByUserID(userID).ifPresent(user -> {
            for (var list : lists.findOwnedForUpdate(userID)) {
                lists.removeListSaves(list.getId());
                lists.delete(list);
            }
            likes.removeUserVotes(userID);
            reviews.deleteByReviewer_UserID(userID);
            benchRepository.clearOwner(userID);
            photos.clearUploader(userID);
            avatars.findById(userID).ifPresent(avatars::delete);
            userRepository.delete(user);
            refreshTokens.deleteAllByUser(userID);
        });
    }

    // --- Bancos favoritos del usuario autenticado ---

    @Transactional
    public void addFavoriteBench(String userID, Long benchID) throws UsernameNotFoundException, BenchNotFoundException {
        gal.usc.etse.es.restdemo.model.entity.User user = loadUserByUsername(userID);
        gal.usc.etse.es.restdemo.model.entity.Bench bench = benchRepository.findById(benchID)
                .orElseThrow(() -> new BenchNotFoundException(benchID));

        user.getFavoriteBenches().add(bench);
        userRepository.save(user);
    }

    @Transactional
    public void removeFavoriteBench(String userID, Long benchID) throws UsernameNotFoundException, BenchNotFoundException {
        gal.usc.etse.es.restdemo.model.entity.User user = loadUserByUsername(userID);
        gal.usc.etse.es.restdemo.model.entity.Bench bench = benchRepository.findById(benchID)
                .orElseThrow(() -> new BenchNotFoundException(benchID));

        user.getFavoriteBenches().remove(bench);
        userRepository.save(user);
    }

    // La transacción mantiene abierta la sesión mientras se recorre el Set LAZY
    // y se convierte cada entidad en DTO.
    @Transactional(readOnly = true)
    public Set<Bench> getFavoriteBenches(String userID) throws UsernameNotFoundException {
        gal.usc.etse.es.restdemo.model.entity.User user = loadUserByUsername(userID);
        return user.getFavoriteBenches().stream()
                .map(Bench::from)
                .collect(Collectors.toSet());
    }
}
