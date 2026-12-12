package gal.usc.etse.es.restdemo.service;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchListView;
import gal.usc.etse.es.restdemo.model.entity.BenchList;
import gal.usc.etse.es.restdemo.repository.BenchListRepository;
import gal.usc.etse.es.restdemo.repository.BenchRepository;
import gal.usc.etse.es.utils.patch.JsonPatch;
import gal.usc.etse.es.utils.patch.JsonPatchOperation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class BenchListService {
    private final BenchListRepository lists;
    private final BenchRepository benches;
    private final UserService users;
    private final JsonMapper mapper;

    public BenchListService(BenchListRepository lists, BenchRepository benches, UserService users, JsonMapper mapper) {
        this.lists = lists;
        this.benches = benches;
        this.users = users;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<BenchListView> own(String userId) {
        return lists.findByOwner_UserIDOrderByIdDesc(userId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<BenchListView> saved(String userId) {
        return lists.findSavedBy(userId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<BenchListView> publicLists() {
        return lists.findByPublicListTrueOrderByIdDesc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ListEntry> page(String userId, boolean mine, boolean mostSaved, String text, Pageable pageable) {
        var rows = lists.findVisiblePage(userId, mine, mostSaved, text.strip(), pageable);
        if (rows.isEmpty()) return new PageImpl<>(List.of(), pageable, rows.getTotalElements());
        var byId = lists.findByIdIn(rows.stream().map(BenchListRepository.ListPageRow::getId).toList())
                .stream().collect(Collectors.toMap(BenchList::getId, Function.identity()));
        return rows.map(row -> new ListEntry(view(byId.get(row.getId())), row.getSaved(), row.getSaveCount()));
    }

    public record ListEntry(BenchListView list, boolean saved, long saveCount) { }

    @Transactional(readOnly = true)
    public List<BenchListView> forProfile(String ownerId, String viewerId) {
        return ownerId.equals(viewerId) ? own(ownerId) :
                lists.findByOwner_UserIDAndPublicListTrueOrderByIdDesc(ownerId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public BenchListView get(Long id, String userId) {
        BenchList list = lists.findById(id).orElseThrow(this::notFound);
        if (!list.isPublicList() && !isOwner(list, userId)) {
            throw notFound();
        }
        return view(list);
    }

    public BenchListView create(String userId, String name, boolean publicList, Long benchId) throws BenchNotFoundException {
        BenchList list = new BenchList(users.loadUserByUsername(userId), name.strip(), publicList);
        if (benchId != null) {
            list.getBenches().add(findBench(benchId));
        }
        return view(lists.save(list));
    }

    public BenchListView patch(Long id, String userId, List<JsonPatchOperation> operations) {
        BenchList list = ownForUpdate(id, userId);
        var metadata = mapper.createObjectNode().put("name", list.getName()).put("publicList", list.isPublicList());
        for (JsonPatchOperation operation : operations) {
            if (operation == null || !metadataField(operation.path())
                    || (operation.from() != null && !metadataField(operation.from()))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Só se poden modificar name e publicList");
            }
        }
        JsonNode updated = JsonPatch.apply(operations, metadata);
        JsonNode name = updated.path("name");
        JsonNode visibility = updated.path("publicList");
        if (!name.isString() || name.asString().isBlank() || name.asString().length() > 100 || !visibility.isBoolean()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nome ou visibilidade da lista non válidos");
        }
        boolean publicList = visibility.asBoolean();
        if (list.isPublicList() && !publicList) {
            lists.removeListSaves(id);
        }
        list.update(name.asString().strip(), publicList);
        return view(list);
    }

    public void delete(Long id, String userId) {
        BenchList list = ownForUpdate(id, userId);
        lists.removeListSaves(id);
        lists.delete(list);
    }

    public void addBench(Long id, String userId, Long benchId) throws BenchNotFoundException {
        BenchList list = ownForUpdate(id, userId);
        if (list.getBenches().stream().noneMatch(bench -> benchId.equals(bench.getBenchID()))) {
            list.getBenches().add(findBench(benchId));
        }
    }

    public void removeBench(Long id, String userId, Long benchId) {
        ownForUpdate(id, userId).getBenches().removeIf(bench -> benchId.equals(bench.getBenchID()));
    }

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

    public void unsave(Long id, String userId) {
        lists.findForUpdate(id).ifPresent(list -> lists.removeSave(userId, id));
    }

    private boolean metadataField(JsonPointer path) {
        return path != null && (path.toString().equals("/name") || path.toString().equals("/publicList"));
    }

    private gal.usc.etse.es.restdemo.model.entity.Bench findBench(Long benchId) throws BenchNotFoundException {
        return benches.findById(benchId).orElseThrow(() -> new BenchNotFoundException(benchId));
    }

    private BenchList ownForUpdate(Long id, String userId) {
        BenchList list = lists.findForUpdate(id).orElseThrow(this::notFound);
        if (!isOwner(list, userId)) {
            throw notFound();
        }
        return list;
    }

    private boolean isOwner(BenchList list, String userId) {
        return userId.equals(list.getOwner().getUserID());
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Lista non atopada");
    }

    private BenchListView view(BenchList list) {
        var items = list.getBenches().stream().map(Bench::from).sorted(Comparator.comparing(Bench::benchID)).toList();
        return new BenchListView(list.getId(), list.getName(), list.isPublicList(), list.getOwner().getUserID(), items);
    }
}
