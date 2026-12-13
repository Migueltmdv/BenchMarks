const profileForm = document.getElementById('profileForm');
const profileStatus = document.getElementById('profileMsg');
const currentPassword = document.getElementById('pCurrentPassword');
const avatarFile = document.getElementById('avatarFile');
const avatarStatus = document.getElementById('avatarStatus');
const removeAvatar = document.getElementById('removeAvatar');
const publicProfileDialog = document.getElementById('publicProfileDialog');
const publicProfileBody = document.getElementById('publicProfileBody');
const peopleSearch = document.getElementById('peopleSearch');
const peopleQuery = document.getElementById('peopleQuery');
const peopleStatus = document.getElementById('peopleStatus');
const peopleResults = document.getElementById('peopleResults');
const peoplePages = document.getElementById('peoplePages');
const peoplePrev = document.getElementById('peoplePrev');
const peopleNext = document.getElementById('peopleNext');

const profileFields = {name:'pName', lastName:'pLast', nickname:'pNick', location:'pLocation', description:'pDescription'};

function userPath(userId) {
  return '/users/' + encodeURIComponent(userId);
}

function displayName(user) {
  return user.nickname?.trim() || [user.name, user.lastName].filter(Boolean).join(' ').trim() || user.userID;
}

function putAvatar(container, user) {
  const initials = document.createElement('span');
  initials.className = 'grid h-full w-full place-items-center rounded-full bg-emerald-100 font-semibold text-emerald-950';
  initials.textContent = displayName(user).split(/\s+/).slice(0, 2).map(word => [...word][0] || '').join('').toUpperCase();
  initials.setAttribute('aria-hidden', 'true');
  container.replaceChildren(initials);
  if (!user.hasAvatar) return;

  const session = currentSession();
  protectedImageUrl(userPath(user.userID) + '/avatar').then(url => {
    if (session !== currentSession() || container.firstChild !== initials) {
      URL.revokeObjectURL(url);
      return;
    }
    const image = document.createElement('img');
    image.alt = '';
    image.className = 'h-full w-full rounded-full object-cover';
    image.addEventListener('error', () => {
      if (container.firstChild === image) container.replaceChildren(initials);
    }, {once:true});
    showBlobImage(image, url);
    container.replaceChildren(image);
  }).catch(() => {
    // Se a imaxe non está dispoñible, quedan as iniciais.
  });
}

function setProfileStatus(element, message, error = false) {
  flash(element, message, error ? 'error' : 'success');
}

function renderMyIdentity(user) {
  document.getElementById('myProfileName').textContent = displayName(user);
  document.getElementById('myProfileHandle').textContent = '@' + user.userID;
  putAvatar(document.getElementById('myProfileAvatar'), user);
  removeAvatar.classList.toggle('hidden', !user.hasAvatar);
}

async function loadProfile() {
  const session = currentSession();
  const user = await api(userPath(currentUserID()) + '/summary');
  if (session !== currentSession()) return;
  for (const [field, id] of Object.entries(profileFields)) {
    document.getElementById(id).value = user[field] || '';
  }
  document.getElementById('pPassword').value = '';
  currentPassword.value = '';
  profileStatus.textContent = '';
  avatarStatus.textContent = '';
  renderMyIdentity(user);
}

profileForm.addEventListener('submit', async event => {
  event.preventDefault();
  const submit = profileForm.querySelector('[type="submit"]');
  const password = document.getElementById('pPassword');
  const passwordError = password.value ? validatePassword(password.value) : '';
  if (passwordError) {
    fieldError(password, passwordError);
    return;
  }
  if (password.value && !currentPassword.value) {
    fieldError(currentPassword, 'Indica o contrasinal actual para cambialo.');
    return;
  }
  const body = Object.fromEntries(Object.entries(profileFields).map(([field, id]) => [field, document.getElementById(id).value]));
  if (password.value) {
    body.password = password.value;
    body.currentPassword = currentPassword.value;
  }
  const session = currentSession();
  const path = userPath(currentUserID());
  setBusy(submit, true);
  setProfileStatus(profileStatus, '');
  try {
    await api(path, {method:'PUT', body:JSON.stringify(body)});
    const user = await api(path + '/summary');
    if (session !== currentSession()) return;
    renderMyIdentity(user);
    password.value = '';
    currentPassword.value = '';
    setProfileStatus(profileStatus, 'Perfil actualizado.');
  } catch (error) {
    if (session === currentSession()) showFormError(profileForm, profileStatus, error);
  } finally {
    setBusy(submit, false);
  }
});

async function updateAvatar(options, success) {
  const session = currentSession();
  const path = userPath(currentUserID());
  avatarFile.disabled = true;
  removeAvatar.disabled = true;
  try {
    await api(path + '/avatar', options);
    const user = await api(path + '/summary');
    if (session !== currentSession()) return;
    renderMyIdentity(user);
    setProfileStatus(avatarStatus, success);
  } catch (error) {
    if (session === currentSession()) setProfileStatus(avatarStatus, errorText(error), true);
  } finally {
    avatarFile.disabled = false;
    removeAvatar.disabled = false;
    avatarFile.value = '';
  }
}

avatarFile.addEventListener('change', async () => {
  const file = avatarFile.files[0];
  if (!file) return;
  let error = imageFileError(file);
  if (!error) {
    try {
      const image = await readImageFile(file);
      if (image.width > 2048 || image.height > 2048) error = 'A foto non pode superar os 2048 × 2048 píxeles.';
    } catch (readError) {
      error = errorText(readError);
    }
  }
  if (error) {
    setProfileStatus(avatarStatus, error, true);
    avatarFile.value = '';
    return;
  }
  flash(avatarStatus, 'Subindo a foto…', 'info');
  const body = new FormData();
  body.append('photo', file);
  updateAvatar({method:'PUT', body}, 'Foto de perfil actualizada.');
});
removeAvatar.addEventListener('click', () => updateAvatar({method:'DELETE'}, 'Foto de perfil retirada.'));
document.getElementById('previewProfile').addEventListener('click', () => openPublicProfile(currentUserID()));
document.getElementById('closePublicProfile').addEventListener('click', () => publicProfileDialog.close());

let profileRequest = 0;
async function openPublicProfile(userId) {
  const request = ++profileRequest;
  const session = currentSession();
  publicProfileBody.textContent = 'Cargando o perfil…';
  openDialog(publicProfileDialog);
  publicProfileDialog.scrollTop = 0;
  const isCurrent = () => request === profileRequest && session === currentSession() && publicProfileDialog.open;
  try {
    const [profile, reviews] = await Promise.all([
      api(userPath(userId) + '/profile?includeReviews=false'),
      loadProfileReviews(userId, 0)
    ]);
    if (isCurrent()) renderPublicProfile(profile, reviews, isCurrent);
  } catch (error) {
    if (isCurrent()) publicProfileBody.textContent = errorText(error);
  }
}

function renderPublicProfile({user, lists, likes}, reviews, isCurrent) {
  publicProfileBody.innerHTML = `
    <div class="rounded-xl bg-slate-50 p-4">
      <div class="flex items-center gap-4">
        <div data-avatar class="h-16 w-16 shrink-0 rounded-full bg-emerald-100 text-xl"></div>
        <div class="min-w-0">
          <h3 class="break-words text-xl font-semibold text-slate-900">${esc(displayName(user))}</h3>
          <p class="break-words text-sm text-slate-600">@${esc(user.userID)}${user.location ? ' · ' + esc(user.location) : ''}</p>
        </div>
      </div>
      ${user.description ? '<p class="mt-3 whitespace-pre-wrap break-words text-sm text-slate-700">' + esc(user.description) + '</p>' : ''}
    </div>`;
  putAvatar(publicProfileBody.querySelector('[data-avatar]'), user);

  renderProfileReviews(user.userID, reviews, isCurrent);

  const listItems = profileSection('Listas', lists.length, 'Non hai listas visibles.');
  for (const list of lists) {
    const item = document.createElement('li');
    const detail = document.createElement('details');
    detail.className = 'rounded-xl border border-slate-200 p-3';
    detail.append(createListSummary(list, list.publicList ? 'Pública' : 'Privada'));
    const benches = document.createElement('ul');
    benches.className = 'mt-2 grid gap-2 sm:grid-cols-2';
    if (!list.benches.length) {
      const empty = document.createElement('li');
      empty.className = 'text-sm text-slate-500';
      empty.textContent = 'Lista sen bancos.';
      benches.append(empty);
    }
    for (const bench of list.benches) {
      const row = document.createElement('li');
      row.append(profileBenchButton(bench, true));
      benches.append(row);
    }
    detail.append(benches);
    item.append(detail);
    listItems.append(item);
  }

  const likedItems = profileSection('Gústame', likes.length, 'Aínda non marcou ningún banco.');
  if (likes.length) likedItems.classList.add('grid', 'sm:grid-cols-2');
  for (const bench of likes) {
    const item = document.createElement('li');
    item.append(profileBenchButton(bench, true));
    likedItems.append(item);
  }
}

function loadProfileReviews(userId, page) {
  return api(userPath(userId) + '/reviews?' + new URLSearchParams({page}));
}

function renderProfileReviews(userId, firstPage, isCurrent) {
  let current = firstPage;
  const items = profileSection('Valoracións', current.page.totalElements, 'Aínda non publicou valoracións.');
  items.replaceChildren(...current.content.map(profileReviewItem));
  if (current.page.totalPages <= 1) return;

  const section = items.parentElement;
  const heading = section.querySelector('h3');
  heading.tabIndex = -1;
  const status = document.createElement('p');
  status.className = 'status-line text-sm';
  status.setAttribute('role', 'status');
  const nav = document.createElement('nav');
  nav.className = 'flex items-center justify-between gap-3';
  nav.setAttribute('aria-label', 'Páxinas de valoracións');
  nav.innerHTML = `
    <button type="button" class="rounded-lg border px-3 py-1.5 disabled:opacity-40">Anterior</button>
    <span class="text-sm text-slate-600" aria-live="polite"></span>
    <button type="button" class="rounded-lg border px-3 py-1.5 disabled:opacity-40">Seguinte</button>`;
  const [prev, label, next] = nav.children;
  section.append(status, nav);

  function updatePager(loading = false) {
    const {number, totalPages} = current.page;
    nav.classList.toggle('flex', totalPages > 1);
    nav.classList.toggle('hidden', totalPages <= 1);
    prev.disabled = loading || number === 0;
    next.disabled = loading || number + 1 >= totalPages;
    label.textContent = `Páxina ${number + 1} de ${totalPages}`;
  }

  async function goTo(page) {
    updatePager(true);
    flash(status, '');
    try {
      let data = await loadProfileReviews(userId, page);
      if (!isCurrent()) return;
      const lastPage = Math.max(0, data.page.totalPages - 1);
      if (page > lastPage) data = await loadProfileReviews(userId, lastPage);
      if (!isCurrent()) return;
      current = data;
      heading.querySelector('span').textContent = `(${data.page.totalElements})`;
      items.replaceChildren(...data.content.map(profileReviewItem));
      if (!data.content.length) flash(status, 'Aínda non publicou valoracións.', 'info');
      heading.focus();
    } catch (error) {
      if (isCurrent()) flash(status, errorText(error), 'error');
    } finally {
      if (isCurrent()) updatePager();
    }
  }

  prev.addEventListener('click', () => goTo(current.page.number - 1));
  next.addEventListener('click', () => goTo(current.page.number + 1));
  updatePager();
}

function profileReviewItem(review) {
  const item = document.createElement('li');
  item.className = 'rounded-xl border border-slate-200 p-3';
  const header = document.createElement('div');
  header.className = 'flex flex-wrap items-center justify-between gap-2';
  if (review.bench) header.append(profileBenchButton(review.bench));
  const mark = document.createElement('span');
  mark.className = 'rounded-lg bg-emerald-50 px-2 py-1 text-sm font-medium text-emerald-950';
  mark.textContent = [formatDate(review.date), review.mark == null ? null : review.mark + '/10'].filter(Boolean).join(' · ');
  header.append(mark);
  item.append(header);
  if (review.note) {
    const comment = document.createElement('p');
    comment.className = 'mt-2 whitespace-pre-wrap break-words text-sm text-slate-700';
    comment.textContent = review.note;
    item.append(comment);
  }
  return item;
}

function profileSection(title, count, emptyMessage) {
  const section = document.createElement('section');
  section.className = 'space-y-2';
  section.innerHTML = `<h3 class="font-semibold text-slate-900">${title} <span class="text-sm font-normal text-slate-600">(${count})</span></h3>`;
  const items = document.createElement('ul');
  items.className = 'gap-2';
  if (count) {
    items.classList.add('grid');
    section.append(items);
  } else {
    const empty = document.createElement('p');
    empty.className = 'text-sm text-slate-500';
    empty.textContent = emptyMessage;
    section.append(empty);
  }
  publicProfileBody.append(section);
  return items;
}

function profileBenchButton(bench, withPhoto = false) {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'flex w-full items-center gap-2 rounded-lg text-left text-sm font-medium text-emerald-950 hover:underline';
  if (withPhoto) {
    button.append(createBenchThumbnail(bench, 'h-12 w-16 shrink-0 rounded-md object-cover'));
  }
  button.append((bench.type || 'Banco') + ' #' + bench.benchID);
  button.addEventListener('click', () => {
    publicProfileDialog.close();
    openBenchReviews(bench);
  });
  return button;
}

let currentSearchPage = 0;
let currentSearchText = '';
let searchRequest = 0;
let searchTimer;
async function loadUserSearch(page, text = currentSearchText) {
  clearTimeout(searchTimer);
  const request = ++searchRequest;
  const session = currentSession();
  currentSearchText = text;
  peopleStatus.textContent = 'Buscando…';
  peopleResults.replaceChildren();
  peoplePages.classList.add('hidden');
  peoplePages.classList.remove('flex');
  try {
    const params = new URLSearchParams({q:text, page, size:12});
    const data = await api('/users/search?' + params);
    if (request !== searchRequest || session !== currentSession()) return;
    currentSearchPage = page;
    peopleStatus.textContent = data.content.length ? '' : 'Non se atoparon usuarios.';
    for (const user of data.content) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'flex min-w-0 items-center gap-3 rounded-xl border border-slate-200 bg-white p-3 text-left hover:border-emerald-400 hover:bg-emerald-50';
      button.innerHTML = `
        <span data-avatar class="h-12 w-12 shrink-0 rounded-full"></span>
        <span class="min-w-0">
          <span class="block break-words font-semibold text-slate-900">${esc(displayName(user))}</span>
          <span class="block break-words text-sm text-slate-600">@${esc(user.userID)}</span>
        </span>`;
      putAvatar(button.querySelector('[data-avatar]'), user);
      button.addEventListener('click', () => openPublicProfile(user.userID));
      peopleResults.append(button);
    }
    const total = data.page?.totalPages || 0;
    peoplePages.classList.toggle('hidden', total <= 1);
    peoplePages.classList.toggle('flex', total > 1);
    document.getElementById('peoplePageNumber').textContent = `Páxina ${page + 1} de ${total}`;
    peoplePrev.disabled = page === 0;
    peopleNext.disabled = page + 1 >= total;
  } catch (error) {
    if (request === searchRequest && session === currentSession()) peopleStatus.textContent = errorText(error);
  }
}

peopleSearch.addEventListener('submit', event => {
  event.preventDefault();
  loadUserSearch(0, peopleQuery.value.trim());
});
peopleQuery.addEventListener('input', () => {
  clearTimeout(searchTimer);
  const session = currentSession();
  searchRequest++;
  peoplePages.classList.add('hidden');
  peoplePages.classList.remove('flex');
  searchTimer = setTimeout(() => {
    if (session === currentSession()) loadUserSearch(0, peopleQuery.value.trim());
  }, 250);
});
peoplePrev.addEventListener('click', () => loadUserSearch(currentSearchPage - 1));
peopleNext.addEventListener('click', () => loadUserSearch(currentSearchPage + 1));
