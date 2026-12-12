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
  {id: 'myLists', scope: 'mine', empty: 'Aínda non tes listas propias nin gardadas.'},
  {id: 'publicLists', scope: 'public', empty: 'Aínda non hai listas públicas.'}
];
let listsSession;
let listSearchText = '';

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
bindCatalogSearch('listSearch', listQuery, text => {
  listSearchText = text;
  loadLists(true);
});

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
  section.nav.classList.toggle('flex', section.total > 1);
  section.label.textContent = `Páxina ${section.page + 1} de ${section.total}`;
  section.prev.disabled = loading || section.page === 0;
  section.next.disabled = loading || section.page + 1 >= section.total;
}

async function loadListPage(section, page = section.page, moveFocus = false) {
  const session = currentSession();
  const request = ++section.request;
  const query = listSearchText;
  updateListPages(section, true);
  flash(section.status, 'Cargando listas…', 'info');
  try {
    const params = new URLSearchParams({scope: section.scope, sort: listSort.value, page, size: 6});
    if (query) params.set('q', query);
    const data = await api(benchListsPath + '/page?' + params);
    if (session !== currentSession() || request !== section.request) return;
    const total = data.page.totalPages;
    const lastPage = Math.max(0, total - 1);
    if (page > lastPage) return await loadListPage(section, lastPage, moveFocus);
    const entries = data.content.map(entry => ({...entry, kind: section.scope === 'public' ? 'public' :
      entry.list.ownerId === currentUserID() ? 'own' : 'saved'}));
    renderListGrid(section.grid, entries, query ? 'Non se atoparon listas.' : section.empty);
    section.page = page;
    section.total = total;
    flash(section.status, '');
    if (moveFocus && !section.grid.closest('.hidden')) document.getElementById(section.id + 'Heading').focus();
  } catch (error) {
    if (session === currentSession() && request === section.request) flash(section.status, errorText(error), 'error');
  } finally {
    if (session === currentSession() && request === section.request) updateListPages(section);
  }
}

function createBenchThumbnail(bench, className) {
  const photo = document.createElement('img');
  photo.alt = '';
  photo.loading = 'lazy';
  photo.className = className;
  photo.addEventListener('error', () => {
    const fallback = fallbackImg(bench.benchID);
    if (photo.getAttribute('src') !== fallback) photo.src = fallback;
  }, {once:true});
  photo.src = benchImgSrc(bench);
  return photo;
}

function createListSummary(list, visibility, saveCount) {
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
  const labels = [visibility, countLabel(list.benches.length, 'banco', 'bancos')];
  if (saveCount != null && list.publicList) labels.push(countLabel(saveCount, 'gardado', 'gardados'));
  meta.textContent = labels.join(' · ');
  heading.append(title, meta);
  summary.append(heading);
  return summary;
}

function renderListGrid(grid, entries, emptyMessage) {
  const opened = new Set([...grid.querySelectorAll('details[open]')].map(details => details.dataset.id));
  grid.replaceChildren();
  if (!entries.length) {
    const empty = document.createElement('p');
    empty.className = 'text-slate-500';
    empty.textContent = emptyMessage;
    grid.append(empty);
    return;
  }
  for (const {list, kind, saved, saveCount} of entries) {
    const color = {own: 'bg-white border-emerald-200', saved: 'bg-emerald-50 border-emerald-200', public: 'bg-white border-slate-200'};
    const label = {own: 'Propia', saved: 'Gardada', public: 'Pública'};
    const details = document.createElement('details');
    details.className = 'bench-list-card min-w-0 rounded-xl border p-3 ' + color[kind];
    details.dataset.id = list.id;
    details.open = opened.has(String(list.id));
    details.innerHTML = `
      <p class="mt-2 text-sm text-slate-600">${kind === 'own' ? (list.publicList ? 'Pública' : 'Privada') :
        'De <button type="button" class="listOwner font-medium text-emerald-950 hover:underline">@' + esc(list.ownerId) + '</button>'}</p>
      <ul class="mt-3 grid grid-cols-2 gap-3"></ul>
      <div class="mt-3 flex flex-wrap gap-2" data-list-actions></div>`;
    details.prepend(createListSummary(list, label[kind], saveCount));
    const items = details.querySelector('ul');
    details.querySelector('.listOwner')?.addEventListener('click', () => openPublicProfile(list.ownerId));
    for (const bench of list.benches) {
      const item = document.createElement('li');
      item.className = 'min-w-0 overflow-hidden rounded-lg border border-slate-200 bg-white';
      const label = (bench.type || 'Banco') + ' #' + bench.benchID;
      const photoButton = document.createElement('button');
      photoButton.type = 'button';
      photoButton.className = 'block w-full text-left text-sm text-emerald-950 hover:underline';
      photoButton.setAttribute('aria-label', 'Ver valoracións de ' + label);
      photoButton.addEventListener('click', () => openBenchReviews(bench));
      const photo = createBenchThumbnail(bench, 'block w-full aspect-video object-cover bg-slate-100');
      const caption = document.createElement('span');
      caption.className = 'block break-words px-2 py-1';
      caption.textContent = label;
      photoButton.append(photo, caption);
      item.append(photoButton);
      if (kind === 'own') {
        listButton(item, 'Quitar', button => listAction(button, list.id + '/benches/' + bench.benchID, 'DELETE', 'Banco quitado da lista.'))
          .setAttribute('aria-label', 'Quitar ' + label + ' da lista «' + list.name + '»');
      }
      items.append(item);
    }
    if (!list.benches.length) {
      const item = document.createElement('li');
      item.className = 'col-span-2 text-sm text-slate-500';
      item.textContent = 'Lista sen bancos.';
      items.append(item);
    }
    const actions = details.querySelector('[data-list-actions]');
    if (kind === 'own') {
      listButton(actions, 'Editar', () => openListDialog({list}));
      listButton(actions, 'Eliminar lista', async button => {
        if (await confirmAction('Queres eliminar a lista «' + list.name + '»?', 'Eliminar')) listAction(button, list.id, 'DELETE', 'Lista eliminada.');
      });
    } else if (list.ownerId !== currentUserID()) {
      listButton(actions, saved ? 'Deixar de gardar' : 'Gardar lista', button =>
        listAction(button, list.id + '/saved', saved ? 'DELETE' : 'PUT', saved ? 'Lista retirada.' : 'Lista gardada.'));
    }
    grid.append(details);
  }
}

function listButton(container, label, action) {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'rounded bg-white px-2 py-1 text-sm text-emerald-950 hover:underline';
  button.textContent = label;
  button.addEventListener('click', () => action(button));
  container.append(button);
  return button;
}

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

async function openListDialog({benchId, list} = {}) {
  if (listDialog.open) return;
  const session = currentSession();
  try {
    const own = benchId ? await api(benchListsPath + '/mine') : [];
    if (session !== currentSession() || listDialog.open) return;
    listForm.reset();
    listDialogError.textContent = '';
    document.getElementById('benchListDialogTitle').textContent =
      list ? 'Editar lista' : benchId ? 'Engadir banco #' + benchId + ' a unha lista' : 'Nova lista';
    const existing = document.getElementById('existingListField');
    existing.classList.toggle('hidden', !benchId || !own.length);
    // As listas que xa teñen o banco aparecen desactivadas.
    listPicker.replaceChildren(...own.map(item => {
      const included = item.benches.some(bench => bench.benchID === benchId);
      const option = new Option(item.name + (included ? ' (xa está nela)' : ''), item.id);
      option.disabled = included;
      return option;
    }), new Option('Crear unha lista', ''));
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
        fieldError(listName, 'Introduce un nome para a lista.');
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
        if (!document.getElementById('listsTab').classList.contains('hidden')) await loadLists();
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

document.getElementById('newListBtn').addEventListener('click', () => openListDialog());
document.getElementById('closeBenchListDialog').addEventListener('click', () => listDialog.close());
