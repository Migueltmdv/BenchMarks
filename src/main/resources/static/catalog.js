// catalog.js: catálogo de bancos (#/) y favoritos (#/favoritos).
//
// Búsqueda, filtros y paginación sobre GET /benches, vista en cuadrícula o en mapa (maps.js) y
// los botones de cada banco: «me gusta», favorito, añadir a lista y borrar. Esos botones y el
// estado que pintan (benchActionButtons, paintRating, benchStats, likedBenchIds) se reutilizan en
// la ficha (bench-detail.js) y los actualiza la actividad en directo (live-events.js).

const CATALOG_PAGE_SIZE = 24;
const NEAR_RADIUS_KM = 5;
const benchSort = document.getElementById('benchSort');
const benchTypeFilter = document.getElementById('benchTypeFilter');
const onlyLikedFilter = document.getElementById('onlyLikedFilter');
const nearMeFilter = document.getElementById('nearMeFilter');
const benchQuery = document.getElementById('benchQuery');
const benchGrid = document.getElementById('benchGrid');
const benchStatus = document.getElementById('benchStatus');
const benchMapPanel = document.getElementById('benchMapPanel');
const benchPages = document.getElementById('benchPages');
const benchPrev = document.getElementById('benchPrev');
const benchNext = document.getElementById('benchNext');
const catalogGridBtn = document.getElementById('catalogGridBtn');
const catalogMapBtn = document.getElementById('catalogMapBtn');

let benchLoadVersion = 0;
let currentBenchPage = 0;
let benchTotalPages = 0;
let benchSearchText = '';
let nearPoint = null;           // {lat, lon} cuando está activo «Preto de min»
let displayedBenches = [];      // bancos de la página actual, para el modo mapa
let catalogMode = 'grid';
let likedBenchIds = new Set();
let favoriteBenchIds = new Set();

// Última media conocida de cada banco, venga de la API o de un evento en directo. Las tarjetas y
// la ficha leen de aquí y no del objeto bench que tengan guardado, que puede estar desfasado.
const benchStats = new Map();
function rememberBenchStats(bench){
  if (bench.reviewCount !== undefined || bench.averageMark !== undefined) {
    benchStats.set(Number(bench.benchID), {averageMark: bench.averageMark, reviewCount: bench.reviewCount});
  }
}
function benchStatsFor(bench){ return benchStats.get(Number(bench.benchID)) || bench; }

// Pinta la nota media como diez tablas de banco (.slat-meter), la cifra y el nº de valoraciones.
function paintRating(element, {averageMark, reviewCount}){
  if (!element) return;
  if (averageMark === undefined && reviewCount === undefined) {
    element.replaceChildren();
    return;
  }
  const count = Number(reviewCount) || 0;
  const empty = !count || averageMark == null || !Number.isFinite(Number(averageMark));
  element.toggleAttribute('data-empty', empty);
  if (empty) {
    element.innerHTML = '<span class="slat-meter" aria-hidden="true"></span><span>Sen valoracións aínda</span>';
    return;
  }
  const mark = formatMark(averageMark), reviews = countLabel(count, 'valoración', 'valoracións');
  const percent = Math.max(0, Math.min(100, Number(averageMark) * 10));
  element.innerHTML = `<span class="slat-meter" style="--value:${percent}%" aria-hidden="true"></span>
    <strong aria-hidden="true">${esc(mark)}</strong><span aria-hidden="true">${esc(reviews)}</span>
    <span class="sr-only">Nota media: ${esc(mark)} de 10, ${esc(reviews)}</span>`;
}

// --- «Me gusta» y favoritos ---

function paintLike(button, liked, likes){
  button.setAttribute('aria-pressed', String(liked));
  button.setAttribute('aria-label', (liked ? 'Quitar o gústame. ' : 'Gústame. ') + likesLabel(likes) + ' este banco');
  button.title = liked ? 'Quitar o gústame' : 'Gústame';
  button.innerHTML = icon('heart') + '<span>' + esc(likes) + '</span>';
}
function paintFavorite(button, favorite){
  button.setAttribute('aria-pressed', String(favorite));
  const label = favorite ? 'Quitar de favoritos' : 'Gardar en favoritos';
  button.title = label;
  button.setAttribute('aria-label', label);
  button.innerHTML = icon('bookmark') + (button.dataset.withLabel ? '<span>' + (favorite ? 'En favoritos' : 'Gardar') + '</span>' : '');
}

// Qué bancos le gustan a la cuenta y cuáles tiene en favoritos, para pintar los botones.
// Sin sesión, ninguno. Un fallo aquí no debe impedir ver el catálogo: se toma como vacío.
async function loadAccountBenchState(){
  if (!isLoggedIn()) {
    likedBenchIds = new Set();
    favoriteBenchIds = new Set();
    return;
  }
  const [liked, favorites] = await Promise.all([
    api('/benches/liked').catch(() => []),
    api('/benches/favorites').catch(() => [])
  ]);
  likedBenchIds = new Set(collectionItems(liked).map(Number));
  favoriteBenchIds = new Set(collectionItems(favorites).map(bench => bench.benchID));
}

async function toggleLike(button, bench){
  if (!requireLogin('marcar os bancos que che gustan')) return;
  const wasLiked = button.getAttribute('aria-pressed') === 'true';
  setBusy(button, true);
  try{
    const updated = await api('/benches/' + bench.benchID + '/like', {method: wasLiked ? 'DELETE' : 'PUT'});
    bench.likes = updated && updated.likes != null ? updated.likes : Math.max(0, (bench.likes ?? 0) + (wasLiked ? -1 : 1));
    if (wasLiked) likedBenchIds.delete(bench.benchID); else likedBenchIds.add(bench.benchID);
    document.querySelectorAll(`[data-like-bench="${bench.benchID}"]`).forEach(other => paintLike(other, !wasLiked, bench.likes));
    // Con el filtro «Só os que me gustan» el banco ya no debería verse: se recarga la página.
    if (wasLiked && onlyLikedFilter.checked && benchGrid.contains(button)) loadBenches();
  }catch(e){ msg(errorText(e)); }
  finally{ setBusy(button, false); }
}

async function toggleFavorite(button, bench){
  if (!requireLogin('gardar bancos en favoritos')) return;
  const favorite = favoriteBenchIds.has(bench.benchID);
  setBusy(button, true);
  try{
    await api('/benches/' + bench.benchID + '/favorite', {method: favorite ? 'DELETE' : 'PUT'});
    if (favorite) favoriteBenchIds.delete(bench.benchID); else favoriteBenchIds.add(bench.benchID);
    document.querySelectorAll(`[data-favorite-bench="${bench.benchID}"]`).forEach(other => paintFavorite(other, !favorite));
    msg(favorite ? 'Banco quitado de favoritos.' : 'Banco gardado en favoritos.', 'success');
    if (favorite && document.getElementById('favoriteGrid').contains(button)) loadFavorites();
  }catch(e){ msg(errorText(e)); }
  finally{ setBusy(button, false); }
}

function canDeleteBench(bench){ return isAdmin() || (Boolean(bench.owner) && bench.owner === currentUserID()); }

async function deleteBench(button, bench, onDeleted){
  if (!await confirmAction('Queres borrar o banco nº ' + bench.benchID + '? Tamén se borrarán as súas valoracións.')) return;
  setBusy(button, true);
  try{
    await api('/benches/' + bench.benchID, {method:'DELETE'});
    msg('Banco borrado.', 'success');
    await onDeleted();
  }catch(e){
    msg(errorText(e));
    setBusy(button, false);
  }
}

// Botones de acción de un banco (tarjeta y ficha). withLabels añade texto visible.
// El de borrar solo aparece para la autora del banco o un admin (el servidor lo vuelve a comprobar).
function benchActionButtons(bench, {withLabels = false, onDeleted} = {}){
  const like = document.createElement('button');
  like.type = 'button';
  like.className = 'icon-action likeBtn' + (withLabels ? ' with-label' : '');
  like.dataset.likeBench = bench.benchID;
  paintLike(like, likedBenchIds.has(bench.benchID), bench.likes ?? 0);
  like.addEventListener('click', () => toggleLike(like, bench));

  const favorite = document.createElement('button');
  favorite.type = 'button';
  favorite.className = 'icon-action favBtn' + (withLabels ? ' with-label' : '');
  favorite.dataset.favoriteBench = bench.benchID;
  if (withLabels) favorite.dataset.withLabel = 'true';
  paintFavorite(favorite, favoriteBenchIds.has(bench.benchID));
  favorite.addEventListener('click', () => toggleFavorite(favorite, bench));

  const list = document.createElement('button');
  list.type = 'button';
  list.className = 'icon-action listBtn' + (withLabels ? ' with-label' : '');
  list.title = 'Engadir a unha lista';
  list.setAttribute('aria-label', 'Engadir o ' + benchName(bench) + ' a unha lista');
  list.innerHTML = icon('list-plus') + (withLabels ? '<span>Engadir a unha lista</span>' : '');
  list.addEventListener('click', () => {
    if (requireLogin('engadir bancos ás túas listas')) openListDialog({benchId: bench.benchID});
  });

  const buttons = [like, favorite, list];
  if (canDeleteBench(bench) && onDeleted) {
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.className = 'icon-action is-danger delBtn' + (withLabels ? ' with-label' : '');
    remove.title = 'Borrar o banco';
    remove.setAttribute('aria-label', 'Borrar o ' + benchName(bench));
    remove.innerHTML = icon('trash') + (withLabels ? '<span>Borrar</span>' : '');
    remove.addEventListener('click', () => deleteBench(remove, bench, onDeleted));
    buttons.push(remove);
  }
  return buttons;
}

// Tarjeta de un banco: foto con la placa, tipo, nota, coordenadas y acciones. Al abrirla se
// recuerda el banco para que la ficha se pinte al instante mientras llega GET /benches/{id}.
function benchCard(bench, onDeleted){
  rememberBenchStats(bench);
  const card = document.createElement('article');
  card.className = 'bench-card';
  card.dataset.benchId = bench.benchID;
  const href = '#/banco/' + encodeURIComponent(bench.benchID);
  const point = BenchMaps.parseBenchCords(bench.cords);
  card.innerHTML = `
    <a class="bench-photo" href="${href}" tabindex="-1" aria-hidden="true">
      <img loading="lazy" decoding="async" alt="">
      <span class="plaque">${esc(benchPlaque(bench))}</span>
    </a>
    <div class="bench-card-body">
      <h2 class="bench-title"><a href="${href}">${esc(typeLabel(bench.type))}<span class="sr-only">, banco nº ${esc(bench.benchID)}</span></a></h2>
      <p class="bench-rating" data-rating-bench="${esc(bench.benchID)}"></p>
      ${point ? `<p class="bench-place">${icon('pin')}<span>${formatCoordinate(point.lat)}, ${formatCoordinate(point.lon)}</span></p>` : ''}
      <div class="bench-actions"></div>
    </div>`;
  card.querySelector('.bench-photo').addEventListener('click', () => rememberBench(bench));
  card.querySelector('.bench-title a').addEventListener('click', () => rememberBench(bench));
  paintRating(card.querySelector('.bench-rating'), benchStatsFor(bench));
  loadBenchImage(card.querySelector('img'), bench);
  card.querySelector('.bench-actions').append(...benchActionButtons(bench, {onDeleted}));
  return card;
}

// --- Carga del catálogo ---

function catalogParams(page){
  const params = new URLSearchParams({page, size: CATALOG_PAGE_SIZE, sort: benchSort.value});
  if (benchSearchText) params.set('q', benchSearchText);
  if (benchTypeFilter.value) params.set('type', benchTypeFilter.value);
  if (onlyLikedFilter.checked) params.set('liked', 'true');
  if (nearPoint) {
    params.set('near', nearPoint.lat + ',' + nearPoint.lon);
    params.set('radius', NEAR_RADIUS_KM);
  }
  return params;
}

function updateBenchPages(loading = false){
  benchPages.classList.toggle('hidden', benchTotalPages <= 1);
  document.getElementById('benchPageNumber').textContent = `Páxina ${currentBenchPage + 1} de ${benchTotalPages}`;
  benchPrev.disabled = loading || currentBenchPage === 0;
  benchNext.disabled = loading || currentBenchPage + 1 >= benchTotalPages;
}

async function goToBenchPage(page){
  if (await loadBenches(page)) {
    document.getElementById('benchHeading').scrollIntoView({behavior: 'smooth', block: 'start'});
    document.getElementById('benchHeading').focus({preventScroll: true});
  }
}

function emptyCatalogMessage(){
  if (onlyLikedFilter.checked) return ['Aínda non marcaches ningún banco', 'Preme o corazón dun banco para atopalo aquí despois.'];
  if (nearPoint) return ['Non hai bancos preto de ti', `Non atopamos ningún a menos de ${NEAR_RADIUS_KM} km. Proba sen este filtro.`];
  if (benchSearchText || benchTypeFilter.value) return ['Non atopamos bancos así', 'Proba con outra busca ou outro tipo.'];
  return ['Aínda non hai bancos', 'Dá de alta o primeiro e empeza o mapa.'];
}

// Carga una página del catálogo. Devuelve true si se pintó. benchLoadVersion descarta respuestas
// de búsquedas anteriores que lleguen tarde; si la página pedida ya no existe (p. ej. tras borrar
// el último banco de la última página), se carga la última que quede.
async function loadBenches(page = currentBenchPage){
  const version = ++benchLoadVersion;
  updateBenchPages(true);
  if (!benchGrid.children.length) showState(benchStatus, 'loading', 'Cargando bancos…');
  try{
    const [data] = await Promise.all([api('/benches?' + catalogParams(page)), loadAccountBenchState()]);
    if (version !== benchLoadVersion) return false;
    const items = collectionItems(data);
    const totalPages = data?.page?.totalPages ?? 0;
    const lastPage = Math.max(0, totalPages - 1);
    if (page > lastPage) return await loadBenches(lastPage);
    const total = data?.page?.totalElements ?? items.length;
    document.getElementById('benchCount').textContent = countLabel(total, 'banco', 'bancos');
    if (items.length) benchStatus.replaceChildren();
    else showState(benchStatus, 'empty', ...emptyCatalogMessage());
    benchGrid.replaceChildren(...items.map(bench => benchCard(bench, () => loadBenches())));
    displayedBenches = items;
    currentBenchPage = page;
    benchTotalPages = totalPages;
    if (catalogMode === 'map') {
      if (items.length) renderCatalogMap();
      else benchMapPanel.replaceChildren();
    }
    return true;
  }catch(error){
    if (version !== benchLoadVersion) return false;
    benchGrid.replaceChildren();
    displayedBenches = [];
    document.getElementById('benchCount').textContent = '';
    benchMapPanel.replaceChildren();
    showLoadError(benchStatus, error, 'Entra para ver os bancos', 'Polo momento o catálogo só está dispoñible con sesión iniciada.');
    return false;
  }finally{
    if (version === benchLoadVersion) updateBenchPages();
  }
}

// Al cerrar sesión: vuelve al estado inicial sin datos de la cuenta anterior.
function resetCatalogState(){
  benchLoadVersion++;
  currentBenchPage = 0;
  benchTotalPages = 0;
  benchSearchText = '';
  nearPoint = null;
  onlyLikedFilter.checked = false;
  nearMeFilter.checked = false;
  likedBenchIds = new Set();
  favoriteBenchIds = new Set();
  benchStats.clear();
  benchGrid.replaceChildren();
  document.getElementById('favoriteGrid').replaceChildren();
  updateBenchPages();
}

bindSearchForm('benchSearch', benchQuery, text => {
  benchSearchText = text;
  loadBenches(0);
});
benchSort.addEventListener('change', () => loadBenches(0));
benchTypeFilter.addEventListener('change', () => loadBenches(0));
onlyLikedFilter.addEventListener('change', () => {
  if (onlyLikedFilter.checked && !requireLogin('ver os bancos que che gustan')) {
    onlyLikedFilter.checked = false;
    return;
  }
  loadBenches(0);
});
nearMeFilter.addEventListener('change', () => {
  if (!nearMeFilter.checked) {
    nearPoint = null;
    loadBenches(0);
    return;
  }
  locateUser(nearMeFilter).then(point => {
    nearPoint = point;
    loadBenches(0);
  }).catch(error => {
    nearMeFilter.checked = false;
    msg(error.message);
  });
});
benchPrev.addEventListener('click', () => goToBenchPage(currentBenchPage - 1));
benchNext.addEventListener('click', () => goToBenchPage(currentBenchPage + 1));

// --- Cuadrícula o mapa ---

function setCatalogMode(mode){
  catalogMode = mode;
  catalogGridBtn.setAttribute('aria-pressed', String(mode === 'grid'));
  catalogMapBtn.setAttribute('aria-pressed', String(mode === 'map'));
  benchGrid.classList.toggle('hidden', mode === 'map');
  benchMapPanel.classList.toggle('hidden', mode !== 'map');
  if (mode === 'map' && displayedBenches.length) renderCatalogMap();
  else benchMapPanel.replaceChildren();
}
function renderCatalogMap(){
  const map = document.createElement('div');
  benchMapPanel.replaceChildren(map);
  BenchMaps.renderBenchMap(map, displayedBenches, {onSelect: openBench, selectLabel: 'Ver o banco'});
}
catalogGridBtn.addEventListener('click', () => setCatalogMode('grid'));
catalogMapBtn.addEventListener('click', () => setCatalogMode('map'));

// --- Favoritos ---

const favoriteStatus = document.getElementById('favoriteStatus');
async function loadFavorites(){
  const grid = document.getElementById('favoriteGrid');
  if (!isLoggedIn()) {
    grid.replaceChildren();
    favoriteStatus.replaceChildren(authGate('Entra para ver os teus favoritos', 'Garda os bancos que queiras volver visitar e atopalos aquí.'));
    return;
  }
  const session = currentSession();
  if (!grid.children.length) showState(favoriteStatus, 'loading', 'Cargando favoritos…');
  try{
    const [items] = await Promise.all([api('/benches/favorites'), loadAccountBenchState()]);
    if (session !== currentSession()) return;
    const benches = collectionItems(items);
    favoriteBenchIds = new Set(benches.map(bench => bench.benchID));
    if (benches.length) favoriteStatus.replaceChildren();
    else showState(favoriteStatus, 'empty', 'Aínda non gardaches ningún banco', 'Preme o marcador dun banco para gardalo aquí.');
    grid.replaceChildren(...benches.map(bench => benchCard(bench, loadFavorites)));
  }catch(e){
    if (session === currentSession()) showLoadError(favoriteStatus, e, 'Entra para ver os teus favoritos', '');
  }
}
