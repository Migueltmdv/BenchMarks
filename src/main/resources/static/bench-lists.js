// bench-lists.js: listas de bancos (#/listas) y el diálogo «Engadir a unha lista».
//
// Dos secciones paginadas sobre GET /bench-lists/page: «mine» (propias, compartidas conmigo y
// guardadas) y «public». Cada lista se despliega con sus bancos, su mapa (maps.js), la exportación
// a KML y la gestión de colaboradores. openListDialog() lo abren también los botones de cada banco
// (catalog.js) y createListSummary() se reutiliza en los perfiles públicos (user-profiles.js).

const benchListsPath = '/bench-lists';
const listDialog = document.getElementById('benchListDialog');
const listForm = document.getElementById('benchListForm');
const listPicker = document.getElementById('existingList');
const listName = document.getElementById('benchListName');
const listVisibility = document.getElementById('benchListVisibility');
const listDialogError = document.getElementById('benchListDialogError');
const listSort = document.getElementById('listSort');
const listQuery = document.getElementById('listQuery');
const listSections = [
  {id: 'myLists', scope: 'mine', empty: ['Aínda non tes listas', 'Crea unha e engádelle os bancos que queiras compartir.'], needsLogin: true},
  {id: 'publicLists', scope: 'public', empty: ['Aínda non hai listas públicas', '']}
];
const LIST_KIND_LABELS = {own: 'Túa', shared: 'Compartida contigo', saved: 'Gardada', public: 'Pública'};
let listsSession;
let listSearchText = '';
// Listas con el mapa abierto: siguen abiertas al recargar tras cualquier cambio.
const openListMaps = new Set();

for (const section of listSections) {
  section.grid = document.getElementById(section.id);
  section.status = document.getElementById(section.id + 'Status');
  section.nav = document.getElementById(section.id + 'Pages');
  section.prev = section.nav.querySelector('[data-prev]');
  section.next = section.nav.querySelector('[data-next]');
  section.label = section.nav.querySelector('[data-page]');
  section.request = 0;
  section.prev.addEventListener('click', () => loadListPage(section, section.page - 1, true));
  section.next.addEventListener('click', () => loadListPage(section, section.page + 1, true));
}
listSort.addEventListener('change', () => loadLists(true));
bindSearchForm('listSearch', listQuery, text => {
  listSearchText = text;
  loadLists(true);
});

// Recarga las dos secciones. Si cambió la sesión desde la última vez, se vuelve a la primera página.
function loadLists(reset = false) {
  const session = currentSession();
  if (listsSession !== session) {
    listSearchText = listQuery.value.trim();
    reset = true;
  }
  listsSession = session;
  return Promise.all(listSections.map(section => {
    if (reset) {
      section.page = 0;
      section.total = 0;
      section.grid.replaceChildren();
    }
    return loadListPage(section);
  }));
}

function updateListPages(section, loading = false) {
  section.nav.classList.toggle('hidden', section.total <= 1);
  section.label.textContent = `Páxina ${section.page + 1} de ${section.total}`;
  section.prev.disabled = loading || section.page === 0;
  section.next.disabled = loading || section.page + 1 >= section.total;
}

async function loadListPage(section, page = section.page, moveFocus = false) {
  const session = currentSession();
  const request = ++section.request;
  const query = listSearchText;
  if (section.needsLogin && !isLoggedIn()) {
    section.total = 0;
    updateListPages(section);
    section.status.replaceChildren();
    section.grid.replaceChildren(authGate('Entra para ver as túas listas', 'Coas listas podes xuntar bancos por zonas ou paseos e compartilos.'));
    return;
  }
  updateListPages(section, true);
  if (!section.grid.children.length) showState(section.status, 'loading', 'Cargando listas…');
  try {
    const params = new URLSearchParams({scope: section.scope, sort: listSort.value, page, size: 6});
    if (query) params.set('q', query);
    const data = await api(benchListsPath + '/page?' + params);
    if (session !== currentSession() || request !== section.request) return;
    const total = data?.page?.totalPages ?? 0;
    const lastPage = Math.max(0, total - 1);
    if (page > lastPage) return await loadListPage(section, lastPage, moveFocus);
    // role: OWNER (propia), COLLABORATOR (compartida conmigo) o null (guardada). Decide la
    // etiqueta y qué acciones se ofrecen; el servidor vuelve a comprobar los permisos.
    const entries = collectionItems(data).map(entry => ({...entry, kind: section.scope === 'public' ? 'public' :
      entry.role === 'OWNER' || entry.list.ownerId === currentUserID() ? 'own' :
      entry.role === 'COLLABORATOR' ? 'shared' : 'saved'}));
    section.status.replaceChildren();
    if (entries.length) renderListGrid(section.grid, entries);
    else {
      section.grid.replaceChildren();
      if (query) showState(section.status, 'empty', 'Non atopamos listas con ese nome', '');
      else showState(section.status, 'empty', ...section.empty);
    }
    section.page = page;
    section.total = total;
    if (moveFocus && !section.grid.closest('.hidden')) document.getElementById(section.id + 'Heading').focus();
  } catch (error) {
    if (session === currentSession() && request === section.request) {
      section.grid.replaceChildren();
      showLoadError(section.status, error, 'Entra para ver as listas', 'Polo momento as listas só se ven con sesión iniciada.');
    }
  } finally {
    if (session === currentSession() && request === section.request) updateListPages(section);
  }
}

// Cabecera plegable de una lista: miniaturas de los primeros bancos, nombre, etiqueta y contadores.
function createListSummary(list, label, saveCount) {
  const summary = document.createElement('summary');
  summary.className = 'bench-list-summary';
  const preview = list.benches.slice(0, 6);
  if (preview.length) {
    const strip = document.createElement('span');
    strip.className = 'bench-list-preview';
    strip.setAttribute('aria-hidden', 'true');
    preview.forEach((bench, index) => {
      const photo = createBenchThumbnail(bench, 'bench-list-preview-photo');
      photo.style.zIndex = preview.length - index;
      strip.append(photo);
    });
    summary.append(strip);
  }
  const heading = document.createElement('span');
  heading.className = 'bench-list-summary-heading';
  const title = document.createElement('strong');
  title.textContent = list.name;
  const meta = document.createElement('span');
  meta.className = 'bench-list-summary-meta';
  const tag = document.createElement('span');
  tag.className = 'tag';
  tag.textContent = label;
  const counts = [countLabel(list.benches.length, 'banco', 'bancos')];
  if (saveCount != null && list.publicList) counts.push(countLabel(saveCount, 'vez gardada', 'veces gardada'));
  meta.append(tag, counts.join(', '));
  heading.append(title, meta);
  summary.append(heading);
  return summary;
}

function listBenchItem(list, bench, editable) {
  const item = document.createElement('li');
  item.className = 'list-bench';
  const name = benchName(bench);
  const open = document.createElement('button');
  open.type = 'button';
  open.setAttribute('aria-label', 'Ver o ' + name);
  open.addEventListener('click', () => openBench(bench));
  const caption = document.createElement('span');
  caption.className = 'list-bench-caption';
  caption.textContent = name;
  open.append(createBenchThumbnail(bench, ''), caption);
  const links = document.createElement('div');
  links.className = 'list-bench-links';
  const mapsUrl = BenchMaps.googleMapsUrl(bench);
  if (mapsUrl) {
    const link = document.createElement('a');
    link.href = mapsUrl;
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    link.className = 'button-link';
    link.textContent = 'Google Maps';
    link.setAttribute('aria-label', 'Abrir o ' + name + ' en Google Maps');
    links.append(link);
  }
  if (editable) {
    const remove = listButton(links, 'Quitar', button => listAction(button, list.id + '/benches/' + bench.benchID, 'DELETE', 'Banco quitado da lista.'), 'link-danger');
    remove.setAttribute('aria-label', 'Quitar o ' + name + ' da lista «' + list.name + '»');
  }
  item.append(open, links);
  return item;
}

function renderListGrid(grid, entries) {
  const opened = new Set([...grid.querySelectorAll('details[open]')].map(details => details.dataset.id));
  grid.replaceChildren();
  for (const {list, kind, saved, saveCount} of entries) {
    const editable = kind === 'own' || kind === 'shared';
    const details = document.createElement('details');
    details.className = 'bench-list-card';
    details.dataset.id = list.id;
    details.open = opened.has(String(list.id));
    details.innerHTML = `
      <p class="muted small mt-3">${kind === 'own' ? (list.publicList ? 'Calquera persoa pode vela.' : 'Só a ves ti e quen colabore.') :
        'De <button type="button" class="listOwner button-link">@' + esc(list.ownerId) + '</button>'}</p>
      <ul class="list-bench-grid"></ul>
      <div class="list-actions" data-list-actions></div>
      <div class="mt-3 hidden" data-list-map></div>
      <div class="mt-4" data-list-members></div>`;
    details.prepend(createListSummary(list, LIST_KIND_LABELS[kind], saveCount));
    const items = details.querySelector('ul');
    details.querySelector('.listOwner')?.addEventListener('click', () => openPublicProfile(list.ownerId));
    for (const bench of list.benches) items.append(listBenchItem(list, bench, editable));
    if (!list.benches.length) {
      const item = document.createElement('li');
      item.className = 'muted small';
      item.textContent = 'Esta lista aínda non ten bancos.';
      items.append(item);
    }
    const actions = details.querySelector('[data-list-actions]');
    addListMapActions(details, actions, list);
    renderListMembers(details.querySelector('[data-list-members]'), list, kind);
    if (kind === 'shared') {
      listButton(actions, 'Saír da lista', async button => {
        if (await confirmAction('Queres saír da lista «' + list.name + '»? Deixarás de poder engadir bancos nela.', 'Saír'))
          listAction(button, list.id + '/members/' + encodeURIComponent(currentUserID()), 'DELETE', 'Saíches da lista.');
      });
    }
    if (kind === 'own') {
      listButton(actions, 'Editar', () => openListDialog({list}));
      listButton(actions, 'Eliminar', async button => {
        if (await confirmAction('Queres eliminar a lista «' + list.name + '»?', 'Eliminar')) listAction(button, list.id, 'DELETE', 'Lista eliminada.');
      }, 'danger');
    } else if (list.ownerId !== currentUserID() && kind !== 'shared') {
      listButton(actions, saved ? 'Deixar de gardar' : 'Gardar lista', button => {
        if (requireLogin('gardar listas doutras persoas'))
          listAction(button, list.id + '/saved', saved ? 'DELETE' : 'PUT', saved ? 'Lista retirada das túas.' : 'Lista gardada.');
      });
    }
    grid.append(details);
  }
}

// --- Mapa de la lista (maps.js) y exportación a KML (GET /bench-lists/{id}/map) ---

function addListMapActions(details, actions, list) {
  const panel = details.querySelector('[data-list-map]');
  const toggle = listButton(actions, 'Ver no mapa', () => {
    const show = panel.classList.contains('hidden');
    if (show) openListMaps.add(list.id); else openListMaps.delete(list.id);
    showListMap(panel, toggle, list, show);
  });
  toggle.setAttribute('aria-expanded', 'false');
  toggle.disabled = !list.benches.length;
  listButton(actions, 'Exportar KML', button => exportListKml(button, list)).disabled = !list.benches.length;
  if (openListMaps.has(list.id) && list.benches.length && details.open) {
    // Espera a que la tarjeta esté en el documento para que el mapa conozca su tamaño.
    requestAnimationFrame(() => showListMap(panel, toggle, list, true));
  }
  // Leaflet mide el contenedor al crearse: si la tarjeta estaba plegada, se recalcula al abrirla.
  details.addEventListener('toggle', () => {
    if (details.open) panel.querySelector('.bench-map')?._benchMap?.invalidateSize();
  });
}

function showListMap(panel, toggle, list, show) {
  panel.classList.toggle('hidden', !show);
  toggle.textContent = show ? 'Ocultar o mapa' : 'Ver no mapa';
  toggle.setAttribute('aria-expanded', String(show));
  if (!show) {
    panel.replaceChildren();
    return;
  }
  const map = document.createElement('div');
  map.setAttribute('role', 'region');
  map.setAttribute('aria-label', 'Mapa dos bancos da lista «' + list.name + '»');
  panel.replaceChildren(map);
  BenchMaps.renderBenchMap(map, list.benches, {onSelect: openBench});
}

// El KML se pide con apiFetch (una lista privada necesita el JWT, que un enlace normal no enviaría)
// y se guarda como fichero para importarlo en Google My Maps.
async function exportListKml(button, list) {
  setBusy(button, true);
  try {
    const response = await apiFetch(benchListsPath + '/' + list.id + '/map?format=kml',
      {headers: {Accept: 'application/vnd.google-earth.kml+xml'}});
    const blob = await response.blob();
    const filename = /filename="?([^";]+)"?/.exec(response.headers.get('content-disposition') || '')?.[1] || 'lista.kml';
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.append(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    msg('KML descargado. Para velo en Google My Maps: Crear mapa e Importar.', 'success');
  } catch (error) {
    msg(errorText(error));
  } finally {
    setBusy(button, false);
  }
}

// --- Colaboradores: la propietaria los añade y quita; quien colabora puede añadir bancos ---

function renderListMembers(container, list, kind) {
  const members = list.members || [];
  if (kind !== 'own' && !members.length) return;
  const title = document.createElement('p');
  title.className = 'field-label';
  title.textContent = members.length ? 'Colaboran' : 'Sen colaboradores. Engade a alguén para editala xuntos.';
  if (!members.length) title.className = 'field-hint';
  container.append(title);
  if (members.length) {
    const people = document.createElement('ul');
    people.className = 'member-list';
    for (const member of members) {
      const item = document.createElement('li');
      item.className = 'member-pill';
      const name = document.createElement('button');
      name.type = 'button';
      name.className = 'member-name';
      name.textContent = member.displayName === member.userId ? '@' + member.userId : member.displayName + ' (@' + member.userId + ')';
      name.addEventListener('click', () => openPublicProfile(member.userId));
      item.append(name);
      if (kind === 'own') {
        const remove = listButton(item, '', button => listAction(button, list.id + '/members/' + encodeURIComponent(member.userId), 'DELETE',
          '@' + member.userId + ' xa non colabora na lista.'), 'icon');
        remove.setAttribute('aria-label', 'Quitar a @' + member.userId + ' da lista «' + list.name + '»');
        remove.title = 'Quitar';
      }
      people.append(item);
    }
    container.append(people);
  }
  if (kind !== 'own') return;
  const form = document.createElement('form');
  form.className = 'member-form';
  const input = document.createElement('input');
  input.name = 'member';
  input.maxLength = 100;
  input.placeholder = 'Nome de usuario';
  input.autocomplete = 'off';
  input.className = 'input';
  input.setAttribute('aria-label', 'Usuario que colaborará na lista «' + list.name + '»');
  const submit = document.createElement('button');
  submit.type = 'submit';
  submit.className = 'button button-quiet';
  submit.textContent = 'Engadir colaborador';
  form.append(input, submit);
  form.addEventListener('submit', async event => {
    event.preventDefault();
    const userId = input.value.trim().replace(/^@/, '');
    if (!userId) {
      fieldError(input, 'Indica un nome de usuario.');
      return;
    }
    setBusy(submit, true);
    try {
      await api(benchListsPath + '/' + list.id + '/members/' + encodeURIComponent(userId), {method: 'PUT'});
      msg('@' + userId + ' xa pode engadir bancos á lista.', 'success');
      await loadLists();
    } catch (error) {
      msg(error instanceof AppError && error.status === 404 ? 'Non existe ningún usuario @' + userId + '.' : errorText(error));
    } finally {
      setBusy(submit, false);
    }
  });
  container.append(form);
}

// Botón de las tarjetas de lista. style: 'quiet' (por defecto), 'danger', 'link-danger' o 'icon'.
function listButton(container, label, action, style = 'quiet') {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = {
    quiet: 'button button-quiet',
    danger: 'button button-quiet text-danger',
    'link-danger': 'button-link is-danger',
    icon: 'icon-action is-danger is-small'
  }[style];
  if (style === 'icon') button.innerHTML = icon('close');
  else button.textContent = label;
  button.addEventListener('click', () => action(button));
  container.append(button);
  return button;
}

// Petición sin cuerpo sobre /bench-lists/{path}; si va bien, avisa y recarga las listas.
async function listAction(button, path, method, success) {
  setBusy(button, true);
  try {
    await api(benchListsPath + '/' + path, {method});
    msg(success, 'success');
    await loadLists();
  } catch (error) {
    msg(errorText(error));
  } finally {
    setBusy(button, false);
  }
}

function showListDetails(show) {
  document.getElementById('listDetailsFields').classList.toggle('hidden', !show);
  listName.required = show;
}

// Diálogo con tres usos: crear una lista (sin argumentos), editar una propia ({list}) o añadir un
// banco ({benchId}) a una lista existente o a una nueva creada con él.
async function openListDialog({benchId, list} = {}) {
  if (listDialog.open) return;
  const session = currentSession();
  try {
    // Se puede añadir a listas propias y a las compartidas conmigo.
    const own = benchId ? (await Promise.all([api(benchListsPath + '/mine'), api(benchListsPath + '/shared')])).flatMap(collectionItems) : [];
    if (session !== currentSession() || listDialog.open) return;
    listForm.reset();
    flash(listDialogError, '');
    document.getElementById('benchListDialogTitle').textContent =
      list ? 'Editar a lista' : benchId ? 'Engadir o banco nº ' + benchId + ' a unha lista' : 'Nova lista';
    const existing = document.getElementById('existingListField');
    existing.classList.toggle('hidden', !benchId || !own.length);
    // Las listas que ya tienen el banco aparecen desactivadas.
    listPicker.replaceChildren(...own.map(item => {
      const included = item.benches.some(bench => bench.benchID === benchId);
      const shared = item.ownerId !== currentUserID() ? ' (de @' + item.ownerId + ')' : '';
      const option = new Option(item.name + shared + (included ? ' (xa está nela)' : ''), item.id);
      option.disabled = included;
      return option;
    }), new Option('Crear unha lista nova', ''));
    listPicker.value = listPicker.querySelector('option:not(:disabled)').value;
    if (list) {
      listName.value = list.name;
      listVisibility.value = list.publicList ? 'public' : 'private';
    }
    showListDetails(!benchId || !listPicker.value);
    listPicker.onchange = () => showListDetails(!listPicker.value);
    listForm.onsubmit = async event => {
      event.preventDefault();
      const submit = listForm.querySelector('[type="submit"]');
      const name = listName.value.trim();
      if (!(benchId && listPicker.value) && !name) {
        fieldError(listName, 'Pon un nome á lista.');
        return;
      }
      setBusy(submit, true);
      flash(listDialogError, '');
      try {
        let success;
        if (benchId && listPicker.value) {
          await api(benchListsPath + '/' + listPicker.value + '/benches/' + benchId, {method:'PUT'});
          success = 'Engadido á lista «' + listPicker.selectedOptions[0].text + '».';
        } else {
          const publicList = listVisibility.value === 'public';
          if (list) {
            await api(benchListsPath + '/' + list.id, {
              method:'PATCH',
              headers:{'Content-Type':'application/json-patch+json'},
              body:JSON.stringify([
                {op:'replace', path:'/name', value:name},
                {op:'replace', path:'/publicList', value:publicList}
              ])
            });
          } else {
            await api(benchListsPath, {method:'POST', body:JSON.stringify({name, publicList, benchId})});
          }
          success = list ? 'Lista actualizada.' : benchId ? 'Creouse a lista «' + name + '» co banco.' : 'Lista «' + name + '» creada.';
        }
        listDialog.close();
        msg(success, 'success');
        if (currentRoute?.view === 'lists') await loadLists();
      } catch (error) {
        showFormError(listForm, listDialogError, error);
      } finally {
        setBusy(submit, false);
      }
    };
    openDialog(listDialog);
  } catch (error) {
    if (session === currentSession()) msg(errorText(error));
  }
}

document.getElementById('newListBtn').addEventListener('click', () => {
  if (requireLogin('crear listas')) openListDialog();
});
document.getElementById('closeBenchListDialog').addEventListener('click', () => listDialog.close());
