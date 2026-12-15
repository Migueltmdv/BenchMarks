// user-profiles.js: perfil propio (#/perfil), perfiles públicos (diálogo) y búsqueda de personas
// (#/persoas).
//
// El perfil se edita con JSON Patch y el avatar se sube como multipart. openPublicProfile() se abre
// desde cualquier @usuario de la interfaz (fichas, valoraciones, listas); putAvatar() lo usa también
// auth.js para el avatar de la cabecera.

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
  return personName(user) || user.userID;
}

// Avatar: primero las iniciales y, si tiene foto, se sustituyen por ella cuando llega. Si mientras
// tanto cambió la sesión o se volvió a pintar el contenedor, la foto se descarta.
function putAvatar(container, user) {
  const initials = document.createElement('span');
  initials.textContent = displayName(user).split(/[\s._-]+/).filter(Boolean).slice(0, 2).map(word => [...word][0] || '').join('').toUpperCase();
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
    image.addEventListener('error', () => {
      if (container.firstChild === image) container.replaceChildren(initials);
    }, {once:true});
    showBlobImage(image, url);
    container.replaceChildren(image);
  }).catch(() => {
    // Si la imagen no está disponible, se quedan las iniciales.
  });
}

function renderMyIdentity(user) {
  document.getElementById('myProfileName').textContent = displayName(user);
  document.getElementById('myProfileHandle').textContent = '@' + user.userID;
  putAvatar(document.getElementById('myProfileAvatar'), user);
  putAvatar(document.getElementById('accountAvatar'), user);
  removeAvatar.classList.toggle('hidden', !user.hasAvatar);
}

// Avatar de la cabecera con la foto real (renderAccount solo pone las iniciales, porque el JWT no
// dice si la cuenta tiene foto).
async function loadAccountAvatar() {
  const session = currentSession();
  try {
    const user = await api(userPath(currentUserID()) + '/summary');
    if (session === currentSession()) putAvatar(document.getElementById('accountAvatar'), user);
  } catch {
    // Sin datos se quedan las iniciales.
  }
}

async function enterProfile() {
  const logged = isLoggedIn();
  const gate = document.getElementById('profileGate');
  gate.classList.toggle('hidden', logged);
  document.getElementById('profileContent').classList.toggle('hidden', !logged);
  if (!logged) {
    gate.replaceChildren(authGate('Inicia sesión para editar o teu perfil', 'Pon a túa foto, conta algo sobre ti e mira as túas valoracións.'));
    return;
  }
  try {
    await loadProfile();
  } catch (error) {
    msg(errorText(error));
  }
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
  flash(profileStatus, '');
  flash(avatarStatus, '');
  renderMyIdentity(user);
}

// Los cambios del perfil se envían como JSON Patch (una operación replace por campo). Para cambiar
// la contraseña el servidor exige también la actual (currentPassword).
profileForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (!requireLogin('editar o teu perfil')) return;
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
  const changes = Object.entries(profileFields).map(([field, id]) => ({op:'replace', path:'/' + field, value:document.getElementById(id).value}));
  if (password.value) {
    changes.push({op:'replace', path:'/password', value:password.value}, {op:'replace', path:'/currentPassword', value:currentPassword.value});
  }
  const session = currentSession();
  const path = userPath(currentUserID());
  setBusy(submit, true);
  flash(profileStatus, '');
  try {
    await api(path, {method:'PATCH', headers:{'Content-Type':'application/json-patch+json'}, body:JSON.stringify(changes)});
    const user = await api(path + '/summary');
    if (session !== currentSession()) return;
    renderMyIdentity(user);
    password.value = '';
    currentPassword.value = '';
    flash(profileStatus, 'Perfil gardado.', 'success');
  } catch (error) {
    if (session === currentSession()) showFormError(profileForm, profileStatus, error);
  } finally {
    setBusy(submit, false);
  }
});

// Sube (PUT) o quita (DELETE) el avatar y vuelve a pintar la identidad con los datos nuevos.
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
    flash(avatarStatus, success, 'success');
  } catch (error) {
    if (session === currentSession()) flash(avatarStatus, errorText(error), 'error');
  } finally {
    avatarFile.disabled = false;
    removeAvatar.disabled = false;
    avatarFile.value = '';
  }
}

// Se comprueba en el cliente el mismo límite que aplica el servidor (2 MB, 2048 × 2048).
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
    flash(avatarStatus, error, 'error');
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

// --- Perfil público (diálogo) ---
// El perfil y su primera página de valoraciones se piden a la vez. isCurrent() comprueba que la
// respuesta sigue valiendo: mismo perfil, misma sesión y diálogo aún abierto.

let profileRequest = 0;
async function openPublicProfile(userId) {
  const request = ++profileRequest;
  const session = currentSession();
  document.getElementById('publicProfileTitle').textContent = '@' + userId;
  showState(publicProfileBody, 'loading', 'Cargando o perfil…');
  openDialog(publicProfileDialog);
  publicProfileBody.scrollTop = 0;
  const isCurrent = () => request === profileRequest && session === currentSession() && publicProfileDialog.open;
  try {
    const [profile, reviews] = await Promise.all([
      api(userPath(userId) + '/profile?includeReviews=false'),
      loadProfileReviews(userId, 0)
    ]);
    if (isCurrent()) renderPublicProfile(profile, reviews, isCurrent);
  } catch (error) {
    if (isCurrent()) showLoadError(publicProfileBody, error, 'Entra para ver os perfís', 'Polo momento os perfís só se ven con sesión iniciada.');
  }
}

function renderPublicProfile({user, lists, likes}, reviews, isCurrent) {
  publicProfileBody.innerHTML = `
    <div>
      <div class="public-profile-head">
        <div data-avatar class="avatar avatar-md"></div>
        <div class="min-w-0">
          <p class="person-name">${esc(displayName(user))}</p>
          <p class="person-handle">@${esc(user.userID)}${user.location ? ', ' + esc(user.location) : ''}</p>
        </div>
      </div>
      ${user.description ? '<p class="mt-3 whitespace-pre-wrap break-words">' + esc(user.description) + '</p>' : ''}
    </div>`;
  putAvatar(publicProfileBody.querySelector('[data-avatar]'), user);

  renderProfileReviews(user.userID, reviews, isCurrent);

  const listItems = profileSection('Listas', lists.length, 'Non ten listas visibles.');
  for (const list of lists) {
    const item = document.createElement('li');
    const detail = document.createElement('details');
    detail.className = 'bench-list-card';
    detail.append(createListSummary(list, list.publicList ? 'Pública' : 'Privada'));
    const benches = document.createElement('ul');
    benches.className = 'mt-3 grid gap-2 sm:grid-cols-2';
    if (!list.benches.length) {
      const empty = document.createElement('li');
      empty.className = 'muted small';
      empty.textContent = 'Esta lista aínda non ten bancos.';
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

  const likedItems = profileSection('Gústanlle', likes.length, 'Aínda non marcou ningún banco.');
  if (likes.length) likedItems.classList.add('sm:grid-cols-2');
  for (const bench of likes) {
    const item = document.createElement('li');
    item.append(profileBenchButton(bench, true));
    likedItems.append(item);
  }
}

function loadProfileReviews(userId, page) {
  return api(userPath(userId) + '/reviews?' + new URLSearchParams({page}));
}

// Valoraciones del perfil con su propio paginador dentro del diálogo.
function renderProfileReviews(userId, firstPage, isCurrent) {
  let current = firstPage;
  const items = profileSection('Valoracións', current.page.totalElements, 'Aínda non publicou valoracións.');
  items.replaceChildren(...collectionItems(current).map(profileReviewItem));
  if (current.page.totalPages <= 1) return;

  const section = items.parentElement;
  const heading = section.querySelector('h3');
  heading.tabIndex = -1;
  const status = document.createElement('p');
  status.className = 'status-line form-message';
  status.setAttribute('role', 'status');
  const nav = document.createElement('nav');
  nav.className = 'pager';
  nav.style.marginTop = '.5rem';
  nav.setAttribute('aria-label', 'Páxinas de valoracións');
  nav.innerHTML = `
    <button type="button" class="button button-quiet">Anterior</button>
    <span aria-live="polite"></span>
    <button type="button" class="button button-quiet">Seguinte</button>`;
  const [prev, label, next] = nav.children;
  section.append(status, nav);

  function updatePager(loading = false) {
    const {number, totalPages} = current.page;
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
      const reviews = collectionItems(data);
      items.replaceChildren(...reviews.map(profileReviewItem));
      if (!reviews.length) flash(status, 'Aínda non publicou valoracións.', 'info');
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
  item.className = 'profile-review';
  const header = document.createElement('div');
  header.className = 'profile-review-head';
  if (review.bench) header.append(profileBenchButton(review.bench));
  const mark = document.createElement('span');
  mark.className = 'mark-badge';
  mark.textContent = review.mark == null ? '' : review.mark + '/10';
  const date = document.createElement('span');
  date.className = 'muted small';
  date.textContent = formatDate(review.date);
  const right = document.createElement('span');
  right.className = 'flex items-center gap-2';
  right.append(date, mark);
  header.append(right);
  item.append(header);
  if (review.note) {
    const comment = document.createElement('p');
    comment.className = 'review-note mt-2 small';
    comment.textContent = review.note;
    item.append(comment);
  }
  return item;
}

function profileSection(title, count, emptyMessage) {
  const section = document.createElement('section');
  section.className = 'profile-section';
  section.innerHTML = `<h3>${esc(title)} <span>(${esc(count)})</span></h3>`;
  const items = document.createElement('ul');
  if (count) section.append(items);
  else {
    const empty = document.createElement('p');
    empty.className = 'muted small';
    empty.textContent = emptyMessage;
    section.append(empty);
  }
  publicProfileBody.append(section);
  return items;
}

function profileBenchButton(bench, withPhoto = false) {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'profile-bench-link';
  if (withPhoto) button.append(createBenchThumbnail(bench, ''));
  button.append(benchName(bench));
  button.addEventListener('click', () => openBench(bench));
  return button;
}

// --- Búsqueda de personas ---
// Se busca mientras se escribe, con 250 ms de espera para no lanzar una petición por tecla.

let currentSearchPage = 0;
let currentSearchText = '';
let searchRequest = 0;
let searchTimer;
async function loadUserSearch(page, text = currentSearchText) {
  clearTimeout(searchTimer);
  const request = ++searchRequest;
  const session = currentSession();
  currentSearchText = text;
  showState(peopleStatus, 'loading', 'Buscando…');
  peopleResults.replaceChildren();
  peoplePages.classList.add('hidden');
  try {
    const params = new URLSearchParams({q:text, page, size:12});
    const data = await api('/users/search?' + params);
    if (request !== searchRequest || session !== currentSession()) return;
    currentSearchPage = page;
    const users = collectionItems(data);
    if (users.length) peopleStatus.replaceChildren();
    else showState(peopleStatus, 'empty', 'Non atopamos a ninguén', 'Proba co nome de usuario ou co alcume.');
    for (const user of users) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'person-card';
      button.innerHTML = `
        <span data-avatar class="avatar avatar-md"></span>
        <span class="min-w-0">
          <span class="person-name">${esc(displayName(user))}</span>
          <span class="person-handle">@${esc(user.userID)}</span>
        </span>`;
      putAvatar(button.querySelector('[data-avatar]'), user);
      button.addEventListener('click', () => openPublicProfile(user.userID));
      peopleResults.append(button);
    }
    const total = data.page?.totalPages || 0;
    peoplePages.classList.toggle('hidden', total <= 1);
    document.getElementById('peoplePageNumber').textContent = `Páxina ${page + 1} de ${total}`;
    peoplePrev.disabled = page === 0;
    peopleNext.disabled = page + 1 >= total;
  } catch (error) {
    if (request === searchRequest && session === currentSession()) {
      showLoadError(peopleStatus, error, 'Entra para buscar persoas', 'Polo momento a busca de persoas só funciona con sesión iniciada.');
    }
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
  searchTimer = setTimeout(() => {
    if (session === currentSession()) loadUserSearch(0, peopleQuery.value.trim());
  }, 250);
});
peoplePrev.addEventListener('click', () => loadUserSearch(currentSearchPage - 1));
peopleNext.addEventListener('click', () => loadUserSearch(currentSearchPage + 1));
