// bench-detail.js: ficha de un banco (#/banco/{id}).
//
// Foto, nota media, mapa con enlaces a Google Maps (maps.js), valoraciones (crear, editar con
// JSON Patch y borrar) y la consulta de sol y sombra por horas. Reutiliza los botones y la nota de
// catalog.js; openBench() es la puerta de entrada desde cualquier otra vista y live-events.js llama
// a refreshOpenReviews() cuando otra persona valora el banco abierto.

const knownBenches = new Map();   // bancos ya vistos, para pintar la ficha mientras se carga
let currentBench = null;
let benchViewRequest = 0;
let reviewsRequest = 0;
const benchDetail = document.getElementById('benchDetail');
const benchDetailStatus = document.getElementById('benchDetailStatus');
const reviewForm = document.getElementById('reviewForm');
const reviewMsg = document.getElementById('reviewMsg');
const reviewsList = document.getElementById('reviewsList');
const reviewGate = document.getElementById('reviewGate');

function rememberBench(bench){ knownBenches.set(Number(bench.benchID), bench); }

// Abre la ficha de un banco desde cualquier vista (listas, mapas, perfiles…).
function openBench(bench){
  rememberBench(bench);
  closeDialogs();
  navigate('/banco/' + bench.benchID);
}

// Si el banco ya se conocía se pinta enseguida y se refresca al llegar la respuesta; los
// contadores de petición descartan respuestas de un banco que ya no está abierto.
async function enterBenchView(id){
  const request = ++benchViewRequest;
  const known = knownBenches.get(id);
  if (known) renderBenchDetail(known);
  else {
    benchDetail.classList.add('hidden');
    showState(benchDetailStatus, 'loading', 'Cargando o banco…');
  }
  try{
    const [bench] = await Promise.all([api('/benches/' + id), loadAccountBenchState()]);
    if (request !== benchViewRequest) return;
    rememberBench(bench);
    renderBenchDetail(bench);
  }catch(error){
    if (request !== benchViewRequest) return;
    currentBench = null;
    benchDetail.classList.add('hidden');
    if (error instanceof AppError && error.status === 404) {
      showState(benchDetailStatus, 'error', 'Este banco non existe', 'Pode que o borrasen. Volve ao catálogo para buscar outro.');
    } else {
      showLoadError(benchDetailStatus, error, 'Entra para ver este banco', 'Polo momento as fichas dos bancos só se ven con sesión iniciada.');
    }
  }
}

function leaveBenchView(){
  benchViewRequest++;
  reviewsRequest++;
  shadeRequest++;
  currentBench = null;
  document.getElementById('benchDetailMap').replaceChildren();
}

// Se llama dos veces al abrir un banco conocido (datos guardados y datos frescos): en la segunda
// (sameBench) no se recargan la foto, el mapa ni las valoraciones.
function renderBenchDetail(bench){
  const sameBench = currentBench && currentBench.benchID === bench.benchID;
  currentBench = bench;
  rememberBenchStats(bench);
  benchDetailStatus.replaceChildren();
  benchDetail.classList.remove('hidden');
  document.title = benchName(bench) + ' · BenchMarks';

  const photo = document.getElementById('benchDetailPhoto');
  if (!sameBench) {
    photo.removeAttribute('src');
    photo.alt = 'Foto do ' + benchName(bench);
    loadBenchImage(photo, bench);
  }
  document.getElementById('benchDetailPlaque').textContent = benchPlaque(bench);
  document.getElementById('benchDetailTitle').textContent = typeLabel(bench.type);

  const meta = document.getElementById('benchDetailMeta');
  meta.replaceChildren();
  const point = BenchMaps.parseBenchCords(bench.cords);
  if (point) meta.append(formatCoordinate(point.lat) + ', ' + formatCoordinate(point.lon));
  if (bench.owner) {
    meta.append(point ? '. Engadido por ' : 'Engadido por ');
    const owner = document.createElement('button');
    owner.type = 'button';
    owner.textContent = '@' + bench.owner;
    owner.addEventListener('click', () => openPublicProfile(bench.owner));
    meta.append(owner);
    if (bench.createdAt) meta.append(' o ' + formatDate(bench.createdAt));
    meta.append('.');
  }

  const rating = document.getElementById('benchDetailRating');
  rating.dataset.ratingBench = bench.benchID;
  paintRating(rating, benchStatsFor(bench));

  document.getElementById('benchDetailActions').replaceChildren(...benchActionButtons(bench, {
    withLabels: true,
    onDeleted: () => navigate('/')
  }));

  const mapsLink = document.getElementById('benchMapsLink');
  const directionsLink = document.getElementById('benchDirectionsLink');
  mapsLink.href = BenchMaps.googleMapsUrl(bench) || '#';
  directionsLink.href = BenchMaps.googleDirectionsUrl(bench) || '#';
  mapsLink.parentElement.classList.toggle('hidden', !point);
  const map = document.getElementById('benchDetailMap');
  map.classList.toggle('hidden', !point);
  if (point && !sameBench) {
    const container = document.createElement('div');
    map.replaceChildren(container);
    BenchMaps.renderBenchMap(container, [bench]);
  }

  if (!sameBench) {
    renderReviewForm();
    resetShadePanel();
    loadBenchReviews();
  }
}

// --- Valoraciones ---

function renderReviewForm(){
  const logged = isLoggedIn();
  reviewForm.classList.toggle('hidden', !logged);
  reviewGate.classList.toggle('hidden', logged);
  if (!logged) {
    reviewGate.replaceChildren(authGate('Inicia sesión para valorar este banco', 'Dá a túa nota do 0 ao 10 e conta que tal se está nel.'));
    return;
  }
  reviewForm.reset();
  fillMarkPicker(reviewForm.querySelector('[data-mark-picker]'));
  flash(reviewMsg, '');
}

function reviewMarkError(value){
  const mark = Number(value);
  return value === '' || !Number.isInteger(mark) || mark < 0 || mark > 10 ? 'Escolle unha nota do 0 ao 10.' : '';
}

// Hasta 200 valoraciones en una sola página, ordenadas de la más reciente a la más antigua.
async function loadBenchReviews(){
  if (!currentBench) return;
  const request = ++reviewsRequest;
  if (!reviewsList.children.length || reviewsList.querySelector('.state')) showState(reviewsList, 'loading', 'Cargando valoracións…');
  try{
    const data = await api('/valoraciones?benchId=' + encodeURIComponent(currentBench.benchID) + '&size=200');
    if (request !== reviewsRequest) return;
    const items = collectionItems(data).slice().sort((a, b) => String(b.date || '').localeCompare(String(a.date || '')));
    if (!items.length) {
      showState(reviewsList, 'empty', 'Ninguén o valorou aínda', isLoggedIn() ? 'Senta nel e sé a primeira persoa en darlle nota.' : '');
      return;
    }
    reviewsList.replaceChildren(...items.map(reviewItem));
  }catch(err){
    if (request === reviewsRequest) showLoadError(reviewsList, err, 'Entra para ler as valoracións', 'Polo momento as valoracións só se ven con sesión iniciada.');
  }
}

function reviewItem(review){
  const reviewer = review.reviewer || {};
  const name = personName(reviewer);
  const own = Boolean(reviewer.userID) && reviewer.userID === currentUserID();
  const item = document.createElement('article');
  item.className = 'review-item';
  item.dataset.reviewId = review.reviewId;
  if (own) item.dataset.own = 'true';
  item.innerHTML = `
    <span class="review-mark" aria-label="Nota: ${esc(review.mark)} de 10">${esc(review.mark)}</span>
    <div class="review-head">
      ${reviewer.userID ? `<button type="button" class="review-author">@${esc(reviewer.userID)}</button>` : '<span>@descoñecido</span>'}
      ${name ? `<span class="muted small">${esc(name)}</span>` : ''}
      <time class="muted small" datetime="${esc(review.date || '')}">${esc(formatDate(review.date))}</time>
    </div>
    ${review.note ? `<p class="review-note">${esc(review.note)}</p>` : ''}
    ${own || isAdmin() ? `<div class="review-tools">
      ${own ? '<button type="button" class="button-link editReviewBtn">Editar</button>' : ''}
      <button type="button" class="button-link is-danger delReviewBtn">Borrar</button>
    </div>` : ''}`;
  item.querySelector('.review-author')?.addEventListener('click', () => openPublicProfile(reviewer.userID));
  item.querySelector('.editReviewBtn')?.addEventListener('click', () => editReview(item, review));
  const deleteButton = item.querySelector('.delReviewBtn');
  deleteButton?.addEventListener('click', async () => {
    if (!await confirmAction(own ? 'Queres borrar a túa valoración?' : 'Queres borrar a valoración de @' + (reviewer.userID || 'descoñecido') + '?')) return;
    setBusy(deleteButton, true);
    try{
      await api('/valoraciones/' + review.reviewId, {method:'DELETE'});
      msg('Valoración borrada.', 'success');
      await loadBenchReviews();
    }catch(err){
      msg(errorText(err));
      setBusy(deleteButton, false);
    }
  });
  return item;
}

// Edición en línea de la valoración propia: PATCH /valoraciones/{id} con JSON Patch.
function editReview(item, review){
  if (item.querySelector('form')) return;
  const form = document.createElement('form');
  form.className = 'grid gap-3 mt-2';
  form.noValidate = true;
  form.innerHTML = `
    <fieldset class="mark-picker"><legend class="field-label">Nota</legend></fieldset>
    <label class="field"><span class="field-label">Comentario <span class="muted">(opcional)</span></span>
      <textarea name="note" maxlength="2000" rows="3" class="textarea"></textarea>
    </label>
    <p class="status-line form-message" role="status"></p>
    <div class="flex justify-end gap-2">
      <button type="button" class="button button-quiet" data-cancel>Cancelar</button>
      <button type="submit" class="button button-primary">Gardar</button>
    </div>`;
  fillMarkPicker(form.querySelector('.mark-picker'), review.mark);
  form.elements.note.value = review.note || '';
  const status = form.querySelector('[role="status"]');
  const view = [...item.children];
  view.slice(1).forEach(child => child.classList.add('hidden'));
  item.append(form);
  form.querySelector('input:checked, input')?.focus();
  form.querySelector('[data-cancel]').addEventListener('click', () => {
    form.remove();
    view.forEach(child => child.classList.remove('hidden'));
    item.querySelector('.editReviewBtn')?.focus();
  });
  form.addEventListener('submit', async event => {
    event.preventDefault();
    const markError = reviewMarkError(form.elements.mark.value);
    if (markError) { flash(status, markError); return; }
    const button = form.querySelector('[type="submit"]');
    setBusy(button, true);
    try{
      await api('/valoraciones/' + review.reviewId, {
        method:'PATCH',
        headers:{'Content-Type':'application/json-patch+json'},
        body:JSON.stringify([
          {op:'replace', path:'/mark', value:Number(form.elements.mark.value)},
          {op:'replace', path:'/note', value:form.elements.note.value.trim()}
        ])
      });
      msg('Valoración actualizada.', 'success');
      await loadBenchReviews();
    }catch(err){
      showFormError(form, status, err);
      setBusy(button, false);
    }
  });
}

reviewForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (!currentBench || !requireLogin('valorar este banco')) return;
  const markError = reviewMarkError(reviewForm.elements.mark.value);
  if (markError) { flash(reviewMsg, markError); reviewForm.querySelector('input[name="mark"]').focus(); return; }
  const note = document.getElementById('reviewNote').value.trim();
  const button = reviewForm.querySelector('[type="submit"]');
  setBusy(button, true);
  flash(reviewMsg, '');
  try{
    await api('/valoraciones', {method:'POST', body:JSON.stringify({
      benchOfReview:{benchID:currentBench.benchID},
      mark:Number(reviewForm.elements.mark.value),
      note:note || null
    })});
    renderReviewForm();
    msg('Valoración publicada.', 'success');
    await loadBenchReviews();
  }catch(err){
    if (err instanceof AppError && err.status === 409) offerEditOwnReview(err);
    else showFormError(reviewForm, reviewMsg, err);
  }finally{ setBusy(button, false); }
});

// 409: esta persona ya valoró el banco. La cabecera Location del error apunta a su valoración;
// se ofrece un botón que lleva a ella y abre su edición.
function offerEditOwnReview(error){
  flash(reviewMsg, 'Xa valoraches este banco. Podes cambiar a túa nota.', 'info');
  const reviewId = /\/(\d+)\/?$/.exec(error.location || '')?.[1];
  const own = reviewId ? reviewsList.querySelector(`[data-review-id="${reviewId}"]`) : reviewsList.querySelector('[data-own]');
  const edit = own?.querySelector('.editReviewBtn');
  if (!edit) return;
  const offer = document.createElement('button');
  offer.type = 'button';
  offer.className = 'button-link ml-2';
  offer.textContent = 'Editar a miña valoración';
  offer.addEventListener('click', () => {
    own.scrollIntoView({behavior: 'smooth', block: 'center'});
    edit.click();
    flash(reviewMsg, '');
  });
  reviewMsg.append(offer);
}

// --- Sol y sombra por horas (GET /benches/{id}/shade) ---

let shadeRequest = 0;
const shadeForm = document.getElementById('shadeForm');
const shadeMsg = document.getElementById('shadeMsg');
const shadeResult = document.getElementById('shadeResult');
const SHADE_REASONS = {
  NIGHT: {icon: 'moon', text: 'Noite'},
  LOW_SUN: {icon: 'sun-low', text: 'Sol baixo, tapado por edificios ou árbores'},
  OVERCAST: {icon: 'cloud', text: 'Ceo cuberto'},
  DIRECT_SUN: {icon: 'sun', text: 'Sol directo'}
};
const SHADE_SOURCES = {
  OPEN_METEO: 'Posición do sol e nubosidade prevista por Open-Meteo.',
  ASTRONOMICAL: 'Só coa posición do sol: agora mesmo non temos a previsión do tempo.'
};
const MSG_SHADE_BUSY = 'Hai demasiadas consultas do tempo á vez. Téntao de novo nuns segundos.';

// Fecha de hoy en hora local con el formato AAAA-MM-DD de <input type="date">
// (toISOString daría la fecha en UTC, que puede ser otro día).
function todayLocalISO(){
  const now = new Date();
  return now.getFullYear() + '-' + String(now.getMonth() + 1).padStart(2, '0') + '-' + String(now.getDate()).padStart(2, '0');
}

function resetShadePanel(){
  shadeRequest++;
  shadeForm.reset();
  shadeForm.elements.date.value = todayLocalISO();
  flash(shadeMsg, '');
  shadeResult.replaceChildren();
  setBusy(shadeForm.querySelector('[type="submit"]'), false);
}

// Una casilla por hora; si el servidor manda un motivo desconocido se deduce de `shaded`.
function shadeHourItem(hour){
  const reason = SHADE_REASONS[hour.reason] || {icon: hour.shaded ? 'cloud' : 'sun', text: hour.reason || ''};
  const item = document.createElement('li');
  item.className = 'shade-hour';
  item.dataset.reason = hour.reason || (hour.shaded ? 'OVERCAST' : 'DIRECT_SUN');
  const label = String(hour.hour).padStart(2, '0') + ':00';
  const extra = [];
  if (hour.cloudCover != null) extra.push(hour.cloudCover + ' % de nubes');
  if (typeof hour.sunElevation === 'number') extra.push('sol a ' + hour.sunElevation.toFixed(1).replace('.', ',') + '°');
  item.title = label + ': ' + reason.text + (extra.length ? ' (' + extra.join(', ') + ')' : '');
  item.innerHTML = `<span class="shade-cell">${icon(reason.icon)}</span><span aria-hidden="true">${esc(String(hour.hour).padStart(2, '0'))}</span>
    <span class="sr-only">${esc(item.title)}</span>`;
  return item;
}

function renderShade(data){
  const hours = Array.isArray(data && data.hours) ? data.hours : [];
  const summary = document.createElement('div');
  summary.className = 'shade-summary';
  summary.innerHTML = `<p><strong>${esc(data.sunnyHours ?? 0)} h</strong> <span class="muted">de sol</span></p>
    <p><strong>${esc(data.shadedHours ?? 0)} h</strong> <span class="muted">de sombra</span></p>`;
  const nodes = [summary];
  if (hours.length) {
    const strip = document.createElement('ol');
    strip.className = 'shade-strip';
    strip.setAttribute('aria-label', 'Sol e sombra por horas o ' + formatDate(data.date));
    hours.forEach(hour => strip.append(shadeHourItem(hour)));
    const legend = document.createElement('div');
    legend.className = 'shade-legend';
    legend.setAttribute('aria-hidden', 'true');
    legend.innerHTML = Object.entries(SHADE_REASONS).map(([key, {text}]) =>
      `<span data-reason="${key}"><i></i>${esc(text.split(',')[0])}</span>`).join('');
    nodes.push(strip, legend);
  } else {
    const empty = document.createElement('p');
    empty.className = 'muted';
    empty.textContent = 'Non hai horas que amosar nese intervalo.';
    nodes.push(empty);
  }
  const source = document.createElement('p');
  source.className = 'field-hint mt-3';
  source.textContent = (SHADE_SOURCES[data.source] || data.sourceDetail || '') + (data.timezone ? ' Horas en ' + data.timezone + '.' : '');
  nodes.push(source);
  shadeResult.replaceChildren(...nodes);
}

shadeForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (!currentBench) return;
  const {date, from, to} = shadeForm.elements;
  if (from.value !== '' && to.value !== '' && Number(from.value) > Number(to.value)) {
    fieldError(to, 'A hora final non pode ser anterior á inicial.');
    return;
  }
  const params = new URLSearchParams();
  if (date.value) params.set('date', date.value);
  if (from.value !== '') params.set('from', from.value);
  if (to.value !== '') params.set('to', to.value);
  const request = ++shadeRequest;
  const button = shadeForm.querySelector('[type="submit"]');
  setBusy(button, true);
  flash(shadeMsg, '');
  showState(shadeResult, 'loading', 'Mirando o ceo…');
  try{
    const data = await api('/benches/' + encodeURIComponent(currentBench.benchID) + '/shade?' + params);
    if (request !== shadeRequest) return;
    renderShade(data || {});
  }catch(err){
    if (request !== shadeRequest) return;
    shadeResult.replaceChildren();
    // 503: el servidor limita las consultas simultáneas a Open-Meteo.
    if (err instanceof AppError && err.status === 503) flash(shadeMsg, MSG_SHADE_BUSY, 'error');
    else if (isAuthError(err) && !isLoggedIn()) shadeResult.replaceChildren(authGate('Entra para consultar a sombra', ''));
    else showFormError(shadeForm, shadeMsg, err);
  }finally{
    if (request === shadeRequest) setBusy(button, false);
  }
});

// Un evento en directo cambió las valoraciones de un banco: se recargan si es el que está abierto,
// salvo que se esté editando o escribiendo en la lista (se perdería lo escrito).
function refreshOpenReviews(benchID){
  if (!currentBench || Number(currentBench.benchID) !== benchID || currentRoute?.view !== 'bench') return;
  if (reviewsList.querySelector('form') || reviewsList.contains(document.activeElement)) return;
  loadBenchReviews();
}
