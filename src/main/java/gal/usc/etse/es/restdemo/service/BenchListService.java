package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchListMap;
import gal.usc.etse.es.restdemo.model.dto.BenchListView;
import gal.usc.etse.es.restdemo.model.dto.ListMember;
import gal.usc.etse.es.restdemo.model.dto.ListRole;
import gal.usc.etse.es.restdemo.model.entity.BenchList;
import gal.usc.etse.es.restdemo.repository.BenchListRepository;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.utils.patch.JsonPatch;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.hateoas.server.core.Relation;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Listas de bancos: propias (públicas o privadas), públicas guardadas de otras personas y compartidas
 * con colaboradores.
 * <ul>
 *   <li>Visibilidad: una lista privada ajena responde 404, igual que una inexistente, para no revelar
 *       que existe. Si quien pide algo solo reservado a la propietaria es colaborador, 403.</li>
 *   <li>Las escrituras cargan la lista con bloqueo de escritura (findForUpdate) para que dos colaboradores
 *       que añaden bancos a la vez no se pisen.</li>
 *   <li>{@code userId} es null para un visitante sin cuenta: no es propietario ni colaborador de nada.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class BenchListService {
    /** Con JSON Patch solo se editan el nombre y la visibilidad. */
    public static final Set<String> PATCHABLE_PATHS = Set.of("/name", "/publicList");

    private final BenchListRepository lists;
    private final BenchRepository benches;
    private final UserService users;
    private final JsonMapper mapper;
    private final Validator validator;

    public BenchListService(BenchListRepository lists, BenchRepository benches, UserService users, JsonMapper mapper,
                            Validator validator) {
        this.lists = lists;
        this.benches = benches;
        this.users = users;
        this.mapper = mapper;
        this.validator = validator;
    }

    /** Campos editables de una lista: el documento sobre el que se aplica el JSON Patch. */
    public record Metadata(
            @NotBlank(message = "Indica un nome para a lista")
            @Size(max = 100, message = "O nome admite ata 100 caracteres")
            String name,
            @NotNull(message = "Indica se a lista é pública")
            Boolean publicList) { }

    @Schema(description = "Lista nunha páxina de resultados, co seu estado para a conta activa")
    @Relation(itemRelation = "list", collectionRelation = "lists")
    public record ListEntry(
            @Schema(description = "A lista") BenchListView list,
            @Schema(description = "Se a conta activa a gardou (sempre false sen sesión)") boolean saved,
            @Schema(description = "Cantas persoas a gardaron", example = "3") long saveCount,
            @Schema(description = "OWNER, COLLABORATOR ou null (gardada, allea ou sen sesión)", nullable = true) ListRole role) { }

    public List<BenchListView> own(String userId) {
        return lists.findByOwner_UserIDOrderByIdDesc(userId).stream().map(this::view).toList();
    }

    public List<BenchListView> saved(String userId) {
        return lists.findSavedBy(userId).stream().map(this::view).toList();
    }

    public List<BenchListView> shared(String userId) {
        return lists.findSharedWith(userId).stream().map(this::view).toList();
    }

    public List<BenchListView> publicLists() {
        return lists.findByPublicListTrueOrderByIdDesc().stream().map(this::view).toList();
    }

    /** En el perfil propio salen también las privadas; en el de otra persona, solo las públicas. */
    public List<BenchListView> forProfile(String ownerId, @Nullable String viewerId) {
        return ownerId.equals(viewerId) ? own(ownerId) :
                lists.findByOwner_UserIDAndPublicListTrueOrderByIdDesc(ownerId).stream().map(this::view).toList();
    }

    /**
     * Página de búsqueda. La consulta paginada devuelve solo ids y contadores; las listas se cargan después
     * en una segunda consulta. REPEATABLE_READ hace que las dos vean la misma instantánea de los datos.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ListEntry> page(@Nullable String userId, boolean mine, boolean mostSaved, String text, Pageable pageable) {
        var rows = lists.findVisiblePage(userId, mine, mostSaved, text.strip(), pageable);
        if (rows.isEmpty()) return new PageImpl<>(List.of(), pageable, rows.getTotalElements());
        var byId = lists.findByIdIn(rows.stream().map(BenchListRepository.ListPageRow::getId).toList())
                .stream().collect(Collectors.toMap(BenchList::getId, Function.identity()));
        return rows.map(row -> new ListEntry(view(byId.get(row.getId())), row.getSaved(), row.getSaveCount(),
                role(byId.get(row.getId()), userId)));
    }

    public BenchListView get(Long id, @Nullable String userId) {
        return view(visible(id, userId));
    }

    public List<ListMember> members(Long id, @Nullable String userId) {
        return members(visible(id, userId));
    }

    /** Mapa de la lista; el controlador lo sirve como GeoJSON o KML según la negociación de contenido. */
    public BenchListMap map(Long id, @Nullable String userId) {
        BenchList list = visible(id, userId);
        return BenchListMap.of(list.getId(), list.getName(), view(list).benches());
    }

    @Transactional
    public BenchListView create(String userId, String name, boolean publicList, @Nullable Long benchId) throws BenchNotFoundException {
        BenchList list = new BenchList(users.loadUserByUsername(userId), name.strip(), publicList);
        if (benchId != null) {
            list.getBenches().add(findBench(benchId));
        }
        return view(lists.save(list));
    }

    /** JSON Patch sobre {name, publicList}: otra ruta da 422 y unos datos no válidos, 400 con 'errors'. */
    @Transactional
    public BenchListView patch(Long id, String userId, List<JsonPatchOperation> operations) {
        BenchList list = ownForUpdate(id, userId);
        JsonNode document = mapper.valueToTree(new Metadata(list.getName(), list.isPublicList()));
        Metadata updated = mapper.convertValue(JsonPatch.apply(operations, document, PATCHABLE_PATHS), Metadata.class);
        var violations = validator.validate(updated);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        // Al hacerla privada desaparece de las listas guardadas por otras personas.
        if (list.isPublicList() && !updated.publicList()) {
            lists.removeListSaves(id);
        }
        list.update(updated.name().strip(), updated.publicList());
        return view(list);
    }

    @Transactional
    public void delete(Long id, String userId) {
        BenchList list = ownForUpdate(id, userId);
        lists.removeListSaves(id);
        lists.delete(list);
    }

    /** Idempotente: añadir un banco que ya está no cambia nada. Vale para la propietaria y los colaboradores. */
    @Transactional
    public void addBench(Long id, String userId, Long benchId) throws BenchNotFoundException {
        BenchList list = editableForUpdate(id, userId);
        if (list.getBenches().stream().noneMatch(bench -> benchId.equals(bench.getBenchID()))) {
            list.getBenches().add(findBench(benchId));
        }
    }

    @Transactional
    public void removeBench(Long id, String userId, Long benchId) {
        editableForUpdate(id, userId).getBenches().removeIf(bench -> benchId.equals(bench.getBenchID()));
    }

    /** Guarda una referencia a la lista pública de otra persona. */
    @Transactional
    public void savePublic(Long id, String userId) {
        BenchList list = lists.findForUpdate(id).orElseThrow(this::notFound);
        if (!list.isPublicList()) {
            throw notFound();
        }
        if (isOwner(list, userId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A lista xa é túa");
        }
        lists.addSave(userId, id);
    }

    /** Idempotente: quitar una referencia que no existe (o de una lista borrada) no es un error. */
    @Transactional
    public void unsave(Long id, String userId) {
        lists.findForUpdate(id).ifPresent(list -> lists.removeSave(userId, id));
    }

    /** Idempotente: añadir dos veces al mismo colaborador no cambia nada. Solo la propietaria. */
    @Transactional
    public void addMember(Long id, String userId, String memberId) {
        BenchList list = ownForUpdate(id, userId);
        if (isOwner(list, memberId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A persoa propietaria xa ten acceso á lista");
        }
        if (!isMember(list, memberId)) {
            list.getMembers().add(users.loadUserByUsername(memberId));
        }
    }

    /** La propietaria quita a cualquier colaborador; un colaborador solo puede quitarse a sí mismo (salir de la lista). */
    @Transactional
    public void removeMember(Long id, String userId, String memberId) {
        BenchList list = lists.findForUpdate(id).orElseThrow(this::notFound);
        if (isOwner(list, userId)) {
            if (userId.equals(memberId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A persoa propietaria non pode saír da súa lista; pode borrala");
            }
        } else if (!isMember(list, userId)) {
            throw notFound();
        } else if (!userId.equals(memberId)) {
            throw ownerOnly();
        }
        list.getMembers().removeIf(member -> memberId.equals(member.getUserID()));
    }

    private BenchList visible(Long id, @Nullable String userId) {
        BenchList list = lists.findById(id).orElseThrow(this::notFound);
        if (!list.isPublicList() && !isOwner(list, userId) && !isMember(list, userId)) {
            throw notFound();
        }
        return list;
    }

    /** Solo la propietaria. A un colaborador se le dice que no puede (403); a cualquier otro, que no existe. */
    private BenchList ownForUpdate(Long id, String userId) {
        BenchList list = lists.findForUpdate(id).orElseThrow(this::notFound);
        if (!isOwner(list, userId)) {
            throw isMember(list, userId) ? ownerOnly() : notFound();
        }
        return list;
    }

    /** Propietaria o colaboradora: pueden añadir y quitar bancos. */
    private BenchList editableForUpdate(Long id, String userId) {
        BenchList list = lists.findForUpdate(id).orElseThrow(this::notFound);
        if (!isOwner(list, userId) && !isMember(list, userId)) {
            throw notFound();
        }
        return list;
    }

    private gal.usc.etse.es.restdemo.model.entity.Bench findBench(Long benchId) throws BenchNotFoundException {
        return benches.findById(benchId).orElseThrow(() -> new BenchNotFoundException(benchId));
    }

    private static boolean isOwner(BenchList list, @Nullable String userId) {
        return userId != null && userId.equals(list.getOwner().getUserID());
    }

    private static boolean isMember(BenchList list, @Nullable String userId) {
        return userId != null && list.getMembers().stream().anyMatch(member -> member.getUserID().equals(userId));
    }

    private static @Nullable ListRole role(BenchList list, @Nullable String userId) {
        return isOwner(list, userId) ? ListRole.OWNER : isMember(list, userId) ? ListRole.COLLABORATOR : null;
    }

    private BenchListView view(BenchList list) {
        var items = list.getBenches().stream().map(Bench::from).sorted(Comparator.comparing(Bench::benchID)).toList();
        return new BenchListView(list.getId(), list.getName(), list.isPublicList(), list.getOwner().getUserID(), items, members(list));
    }

    private static List<ListMember> members(BenchList list) {
        return list.getMembers().stream().map(ListMember::from).sorted(Comparator.comparing(ListMember::userId)).toList();
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Lista non atopada");
    }

    private static ResponseStatusException ownerOnly() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Só a persoa propietaria pode facer isto na lista");
    }
}
