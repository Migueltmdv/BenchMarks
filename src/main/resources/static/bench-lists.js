const benchListsPath = '/bench-lists';
const listDialog = document.getElementById('benchListDialog');
const listForm = document.getElementById('benchListForm');
const listPicker = document.getElementById('existingList');
const listName = document.getElementById('benchListName');
const listVisibility = document.getElementById('benchListVisibility');
const listDialogError = document.getElementById('benchListDialogError');
const listsStatus = document.getElementById('listsStatus');

function listError(error) {
  try {
    const body = JSON.parse(error.message);
    return body.detail || body.message || body.error || 'Non se puido completar a operación.';
  } catch {
    return error.message;
  }
}

async function loadLists() {
  const session = token();
  try {
    const [own, saved, publicLists] = await Promise.all([
      api(benchListsPath + '/mine'),
      api(benchListsPath + '/saved'),
      api(benchListsPath + '/public')
    ]);
    if (session !== token()) return;
    const savedIds = new Set(saved.map(list => list.id));
    renderListGrid('myLists', [
      ...own.map(list => ({list, kind: 'own'})),
      ...saved.map(list => ({list, kind: 'saved'}))
    ], 'Aínda non tes listas propias nin gardadas.', savedIds);
    renderListGrid('publicLists', publicLists.map(list => ({list, kind: 'public'})),
      'Aínda non hai listas públicas.', savedIds);
  } catch (error) {
    if (session === token()) listsStatus.textContent = listError(error);
  }
}

function renderListGrid(id, entries, emptyMessage, savedIds) {
  const grid = document.getElementById(id);
  const collapsed = new Set([...grid.querySelectorAll('details:not([open])')].map(details => details.dataset.id));
  grid.replaceChildren();
  if (!entries.length) {
    const empty = document.createElement('p');
    empty.className = 'text-slate-500';
    empty.textContent = emptyMessage;
    grid.append(empty);
    return;
  }
  for (const {list, kind} of entries) {
    const color = {own: 'bg-white border-emerald-200', saved: 'bg-emerald-50 border-emerald-200', public: 'bg-white border-slate-200'};
    const label = {own: 'Propia', saved: 'Gardada', public: 'Pública'};
    const details = document.createElement('details');
    details.className = 'rounded-xl border p-3 ' + color[kind];
    details.dataset.id = list.id;
    details.open = !collapsed.has(String(list.id));
    details.innerHTML = `
      <summary class="cursor-pointer">
        <strong>${esc(list.name)}</strong>
        <span class="ml-1 text-xs text-slate-600">${label[kind]} · ${list.benches.length} bancos</span>
      </summary>
      <p class="mt-2 text-sm text-slate-600">${kind === 'own' ? (list.publicList ? 'Pública' : 'Privada') :
        'De <button type="button" class="listOwner font-medium text-emerald-950 hover:underline">@' + esc(list.ownerId) + '</button>'}</p>
      <ul class="mt-3 grid grid-cols-2 gap-3"></ul>
      <div class="mt-3 flex flex-wrap gap-2" data-list-actions></div>`;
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
      const photo = document.createElement('img');
      photo.alt = '';
      photo.loading = 'lazy';
      photo.className = 'block w-full aspect-video object-cover bg-slate-100';
      photo.addEventListener('error', () => {
        const fallback = fallbackImg(bench.benchID);
        if (photo.getAttribute('src') !== fallback) photo.src = fallback;
      }, {once:true});
      photo.src = benchImgSrc(bench);
      const caption = document.createElement('span');
      caption.className = 'block break-words px-2 py-1';
      caption.textContent = label;
      photoButton.append(photo, caption);
      item.append(photoButton);
      if (kind === 'own') {
        listButton(item, 'Quitar', button => listAction(button, list.id + '/benches/' + bench.benchID, 'DELETE', 'Banco retirado.'));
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
      listButton(actions, 'Eliminar lista', button => {
        if (confirm('Eliminar a lista «' + list.name + '»?')) listAction(button, list.id, 'DELETE', 'Lista eliminada.');
      });
    } else if (list.ownerId !== currentUserID()) {
      const saved = kind === 'saved' || savedIds.has(list.id);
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
}

async function listAction(button, path, method, success) {
  button.disabled = true;
  try {
    await api(benchListsPath + '/' + path, {method});
    listsStatus.textContent = success;
    await loadLists();
  } catch (error) {
    listsStatus.textContent = listError(error);
  } finally {
    button.disabled = false;
  }
}

function showListDetails(show) {
  document.getElementById('listDetailsFields').classList.toggle('hidden', !show);
  listName.required = show;
}

async function openListDialog({benchId, list} = {}) {
  if (listDialog.open) return;
  const session = token();
  try {
    const own = benchId ? await api(benchListsPath + '/mine') : [];
    if (session !== token() || listDialog.open) return;
    listForm.reset();
    listDialogError.textContent = '';
    document.getElementById('benchListDialogTitle').textContent =
      list ? 'Editar lista' : benchId ? 'Engadir banco #' + benchId + ' a unha lista' : 'Nova lista';
    const existing = document.getElementById('existingListField');
    existing.classList.toggle('hidden', !benchId || !own.length);
    listPicker.replaceChildren(...own.map(item => new Option(item.name, item.id)), new Option('Crear unha lista', ''));
    if (list) {
      listName.value = list.name;
      listVisibility.value = list.publicList ? 'public' : 'private';
    }
    showListDetails(!benchId || !own.length);
    listPicker.onchange = () => showListDetails(!listPicker.value);
    listForm.onsubmit = async event => {
      event.preventDefault();
      const submit = listForm.querySelector('[type="submit"]');
      submit.disabled = true;
      listDialogError.textContent = '';
      try {
        if (benchId && listPicker.value) {
          await api(benchListsPath + '/' + listPicker.value + '/benches/' + benchId, {method:'PUT'});
        } else {
          const name = listName.value.trim();
          const publicList = listVisibility.value === 'public';
          if (!name) throw new Error('Introduce un nome para a lista.');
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
        }
        listDialog.close();
        if (benchId) {
          msg('Banco gardado na lista.', 'text-green-600');
        } else {
          listsStatus.textContent = list ? 'Lista actualizada.' : 'Lista creada.';
          await loadLists();
        }
      } catch (error) {
        listDialogError.textContent = listError(error);
      } finally {
        submit.disabled = false;
      }
    };
    listDialog.showModal();
  } catch (error) {
    if (session === token()) msg(listError(error));
  }
}

document.getElementById('newListBtn').addEventListener('click', () => openListDialog());
document.getElementById('closeBenchListDialog').addEventListener('click', () => listDialog.close());
