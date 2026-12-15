package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.configuration.CacheConfiguration;
import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.DuplicateUserException;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import gal.usc.etse.es.restdemo.model.entity.Role;
import gal.usc.etse.es.restdemo.repository.BenchLikeRepository;
import gal.usc.etse.es.restdemo.repository.BenchListRepository;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.restdemo.repository.PhotoRepository;
import gal.usc.etse.es.restdemo.repository.RefreshTokenRepository;
import gal.usc.etse.es.restdemo.repository.RoleRepository;
import gal.usc.etse.es.restdemo.repository.UserAvatarRepository;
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
 * Casos de uso de las cuentas: registro (con usuario y contraseña o con Google), edición con PUT y JSON Patch,
 * borrado y bancos favoritos. Implementa UserDetailsService para que Spring Security cargue el usuario
 * en el login.
 * <p>
 * El DTO {@link User} es lo que viaja por la red; la entidad solo se usa dentro de las transacciones.
 */
@Service
@NullMarked
@Transactional(readOnly = true)
public class UserService implements UserDetailsService {
    /** Rutas que un JSON Patch puede modificar; el userID no se cambia nunca. */
    public static final Set<String> PATCHABLE_PATHS = Set.of(
            "/name", "/lastName", "/nickname", "/birthday", "/location", "/description", "/password", "/currentPassword");

    // @PersistenceContext inyecta un proxy ligado a la transacción en curso. Va por campo porque el
    // EntityManager no es un bean normal: por constructor falla cuando la cadena de seguridad crea este
    // servicio antes de que Spring Data registre el EntityManager compartido.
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

    public UserService(UserRepository userRepository, RoleRepository roleRepository,
                       BenchRepository benchRepository, BenchListRepository lists, BenchLikeRepository likes,
                       UserAvatarRepository avatars, ValoracionRepository reviews, PhotoRepository photos,
                       RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder, JsonMapper mapper,
                       Validator validator) {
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

    @Override
    public gal.usc.etse.es.restdemo.model.entity.User loadUserByUsername(String username) throws UsernameNotFoundException {
        return userRepository.findByUserID(username).orElseThrow(() -> new UsernameNotFoundException(username));
    }

    /** El listado usa una proyección sin datos privados (UserSummary). */
    public Page<UserSummary> get(PageRequest page) {
        return userRepository.findSummaries(page);
    }

    public User get(String userID) {
        return User.from(loadUserByUsername(userID));
    }

    /** Registro: comprueba que el usuario esté libre, codifica la contraseña y asigna el rol USER. */
    @Transactional
    public User create(User user) throws DuplicateUserException {
        requireAvailableUserId(user.userID());
        var account = newRegisteredUser(user);
        insertAccount(account);
        return User.from(account);
    }

    public Optional<String> findByGoogleSubject(String subject) {
        return userRepository.findByGoogleSubject(subject).map(account -> account.getUserID());
    }

    /** Alta desde Google: la cuenta recibe una contraseña aleatoria que nadie conoce y se vincula al "sub" de Google. */
    @Transactional
    public void registerGoogleUser(String userId, String subject) throws DuplicateUserException {
        requireAvailableUserId(userId);
        var account = newRegisteredUser(new User(userId, null, null, null, null, null, null, UUID.randomUUID().toString(), null, null));
        account.setGoogleSubject(subject);
        insertAccount(account);
    }

    /** Vincula Google a una cuenta local. La fila se bloquea para que dos vinculaciones simultáneas no se pisen. */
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

    /**
     * PUT: reemplazo completo de la representación editable. Los campos que no llegan (o llegan vacíos)
     * quedan a null. La contraseña no forma parte de la representación: solo cambia si se envía una nueva
     * junto con la actual.
     */
    @Transactional
    public User replace(String userID, User user) {
        if (user.userID() != null && !user.userID().equals(userID)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O userID do corpo non coincide co da URL");
        }
        return save(loadUserByUsername(userID), user);
    }

    /**
     * PATCH con JSON Patch. El documento se construye a mano: incluye los dos campos de contraseña (que el
     * DTO no serializa por ser WRITE_ONLY) para que un 'replace' sobre ellos funcione, pero siempre a null,
     * así que el hash actual nunca forma parte del documento y un 'test' no puede sondearlo.
     */
    @Transactional
    public User update(String userID, List<JsonPatchOperation> changes) throws UsernameNotFoundException {
        var db = loadUserByUsername(userID);
        ObjectNode document = mapper.createObjectNode();
        document.put("userID", db.getUserID());
        document.put("name", db.getName());
        document.put("lastName", db.getLastName());
        document.put("nickname", db.getNickname());
        document.put("birthday", db.getBirthday() == null ? null : db.getBirthday().toString());
        document.put("location", db.getLocation());
        document.put("description", db.getDescription());
        document.putNull("password");
        document.putNull("currentPassword");

        JsonNode patched = JsonPatch.apply(changes, document, PATCHABLE_PATHS);
        User updated = mapper.convertValue(patched, User.class);
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        return save(db, updated);
    }

    /**
     * Borra la cuenta con sus listas, colaboraciones, «me gusta», valoraciones, foto de perfil y sesiones.
     * Sus bancos y sus fotos se conservan sin propietario porque los usan otras personas. Se vacían
     * todas las cachés de bancos: el propietario y los contadores de muchos bancos pueden cambiar.
     */
    @Transactional
    @CacheEvict(cacheNames = {CacheConfiguration.BENCH_DETAILS, CacheConfiguration.BENCH_CATALOG}, allEntries = true)
    public void delete(String userID) {
        userRepository.findByUserID(userID).ifPresent(user -> {
            lists.removeMemberships(userID);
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
        });
    }

    /** Idempotente: el Set de favoritos ignora el duplicado. */
    @Transactional
    public void addFavoriteBench(String userID, Long benchID) throws UsernameNotFoundException, BenchNotFoundException {
        loadUserByUsername(userID).getFavoriteBenches().add(findBench(benchID));
    }

    @Transactional
    public void removeFavoriteBench(String userID, Long benchID) throws UsernameNotFoundException, BenchNotFoundException {
        loadUserByUsername(userID).getFavoriteBenches().remove(findBench(benchID));
    }

    /** La transacción de solo lectura de la clase mantiene la sesión abierta mientras se recorre el Set LAZY. */
    public Set<Bench> getFavoriteBenches(String userID) throws UsernameNotFoundException {
        return loadUserByUsername(userID).getFavoriteBenches().stream()
                .map(Bench::from)
                .collect(Collectors.toSet());
    }

    private void requireAvailableUserId(String userId) throws DuplicateUserException {
        var existing = userRepository.findByUserID(userId);
        if (existing.isPresent()) {
            throw new DuplicateUserException(existing.get());
        }
    }

    private gal.usc.etse.es.restdemo.model.entity.User newRegisteredUser(User user) {
        var account = gal.usc.etse.es.restdemo.model.entity.User.from(user, passwordEncoder);
        Role userRole = roleRepository.findByRolename("USER");
        if (userRole != null) account.addRole(userRole);
        return account;
    }

    /**
     * persist() y no save(): con un id asignado a mano, save() haría un merge y, si otra petición
     * registra el mismo usuario entre la comprobación y el commit, sobrescribiría esa cuenta. persist()
     * siempre inserta, así que el segundo registro falla por la clave primaria.
     */
    private void insertAccount(gal.usc.etse.es.restdemo.model.entity.User account) {
        entityManager.persist(account);
    }

    /** Copia la representación editable en la entidad (texto vacío → null) y, si llega, la contraseña nueva. */
    private User save(gal.usc.etse.es.restdemo.model.entity.User db, User user) {
        db.setName(clean(user.name()));
        db.setLastName(clean(user.lastName()));
        db.setNickname(clean(user.nickname()));
        db.setBirthday(user.birthday());
        db.setLocation(clean(user.location()));
        db.setDescription(clean(user.description()));

        boolean passwordChanged = false;
        if (user.password() != null && !user.password().isBlank()) {
            requireCurrentPassword(db, user.currentPassword());
            db.setPassword(passwordEncoder.encode(user.password()));
            passwordChanged = true;
        }
        User saved = User.from(userRepository.save(db));
        // Con la contraseña cambiada se cierran todas las sesiones abiertas: los refresh tokens dejan de valer.
        if (passwordChanged) refreshTokens.deleteAllByUser(db.getUserID());
        return saved;
    }

    /** Cambiar la contraseña exige la actual: así una sesión robada no basta para quedarse con la cuenta. */
    private void requireCurrentPassword(gal.usc.etse.es.restdemo.model.entity.User db, @Nullable String currentPassword) {
        if (db.getPassword() == null || currentPassword == null || currentPassword.isBlank()
                || !passwordEncoder.matches(currentPassword, db.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "O contrasinal actual non é correcto");
        }
    }

    private gal.usc.etse.es.restdemo.model.entity.Bench findBench(Long benchID) throws BenchNotFoundException {
        return benchRepository.findById(benchID).orElseThrow(() -> new BenchNotFoundException(benchID));
    }

    private static @Nullable String clean(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
