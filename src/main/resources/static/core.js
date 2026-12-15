// core.js: base común del cliente web; el resto de scripts dependen de él.
//
// El cliente no usa frameworks ni empaquetador: index.html carga cada fichero como script
// clásico con `defer`, en orden, y todos comparten el ámbito global. Aquí están la sesión (JWT),
// el acceso a la API (apiFetch/api), los avisos y diálogos, el aviso de «inicia sesión» para
// visitantes anónimos y las utilidades de formato. Solo maps.js se carga antes (expone BenchMaps).
// Los textos visibles están en gallego, que es el idioma de la interfaz.

const API = '';
const MSG_OFFLINE = 'Non se pode conectar co servidor. Comproba a conexión e téntao de novo.';
const MSG_EXPIRED = 'A sesión caducou. Entra de novo para seguir.';
const MSG_SERVER = 'Produciuse un erro no servidor. Téntao de novo nuns minutos.';
const MSG_UNEXPECTED = 'Produciuse un erro inesperado. Téntao de novo.';
const STATUS_MESSAGES = {
  400: 'Revisa os datos introducidos.',
  401: 'Precisas iniciar sesión para ver isto.',
  403: 'Non tes permiso para facer isto.',
  404: 'Non se atopou o que buscabas. Pode que xa non exista.',
  405: 'Esta acción non está dispoñible.',
  409: 'A acción choca cos datos actuais.',
  413: 'O ficheiro é demasiado grande.',
  415: 'Formato non admitido.',
  422: 'Non se puido procesar. Se é unha imaxe, usa JPG ou PNG.',
  429: 'Demasiadas peticións seguidas. Agarda un momento.'
};

// Error cuyo mensaje se puede mostrar tal cual a la persona usuaria.
class AppError extends Error {
  constructor(message, status = 0, errors = null, location = null){
    super(message);
    this.name = 'AppError';
    this.status = status;
    this.errors = errors;
    this.location = location;
  }
}

function isAuthError(error){ return error instanceof AppError && error.status === 401; }

// --- Sesión: JWT en localStorage y cookie de renovación HttpOnly ---

function token(){ return localStorage.getItem('token'); }
function setToken(value){ localStorage.setItem('token', String(value).replace(/^Bearer\s+/i, '')); }
function clearToken(){ localStorage.removeItem('token'); }
function isLoggedIn(){ return Boolean(token()); }
// Solo se decodifica el payload para la interfaz (usuario, roles, caducidad); quien valida la
// firma es el servidor. Base64url → Base64 con relleno antes de atob.
function jwtPayload(){
  try{
    const part = token().split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(atob(part.padEnd(Math.ceil(part.length / 4) * 4, '=')));
  }catch{ return {}; }
}
function currentUserID(){ return jwtPayload().sub || ''; }
function isAdmin(){
  const roles = jwtPayload().roles;
  return Array.isArray(roles) && roles.some(role => ['ADMIN', 'ROLE_ADMIN'].includes(String(role).toUpperCase()));
}
// Se da por caducado 10 s antes para no enviar un token que expire durante la petición.
function tokenExpired(){
  const exp = jwtPayload().exp;
  return typeof exp === 'number' && exp * 1000 <= Date.now() + 10000;
}
// Contador de sesiones: cada vista lo guarda al lanzar una petición y descarta la respuesta si
// entretanto se entró o salió. El token no sirve para esto porque cambia en cada renovación.
let sessionEpoch = 0;
function currentSession(){ return sessionEpoch; }

// Mismas reglas de contraseña que valida el servidor, para avisar antes de enviar.
function validatePassword(pw){
  const errors = [];
  if (pw.length < 8) errors.push('mínimo 8 caracteres');
  if (!/[A-Z]/.test(pw)) errors.push('polo menos unha maiúscula');
  if (!/[0-9]/.test(pw)) errors.push('polo menos un número');
  if (pw.length > 100) errors.push('como máximo 100 caracteres');
  return errors.length ? 'O contrasinal debe ter: ' + errors.join(', ') + '.' : '';
}

// --- Comunicación con la API ---

// Convierte una respuesta de error (ProblemDetail) en AppError. Se usa el `detail` del servidor
// si es breve; si no, un texto genérico por código. Nunca se muestra el cuerpo en bruto.
async function problemFrom(response){
  let body = null;
  if ((response.headers.get('content-type') || '').includes('json')) {
    try { body = await response.json(); } catch { body = null; }
  }
  const detail = body && typeof body.detail === 'string' ? body.detail.trim() : '';
  const errors = body && body.errors && typeof body.errors === 'object' ? body.errors : null;
  const message = response.status >= 500 ? MSG_SERVER
    : detail && detail.length <= 300 ? detail
    : STATUS_MESSAGES[response.status] || 'Non se puido completar a operación.';
  return new AppError(message, response.status, errors, response.headers.get('Location'));
}

// Texto para el usuario: el mensaje más los errores por campo que no repita. Los errores que no
// son AppError son fallos del propio cliente: se registran en consola y se muestra uno genérico.
function errorText(error){
  if (!(error instanceof AppError)) {
    console.error(error);
    return MSG_UNEXPECTED;
  }
  const fields = error.errors ? Object.values(error.errors).filter(text => typeof text === 'string' && text && !error.message.includes(text)) : [];
  return [error.message, ...fields].join(' ');
}

// Renueva el JWT con la cookie de refresh (HttpOnly: JavaScript no la ve, el navegador la envía
// solo a /auth). El servidor rota el refresh token en cada uso, así que dos renovaciones a la vez
// harían fallar la segunda: las peticiones que caducan juntas comparten la misma promesa.
// Resuelve true si hay token nuevo.
let refreshing = null;
function refreshSession(){
  refreshing ??= fetch(API + '/auth/refresh', {method:'POST'})
    .then(response => {
      const header = response.ok && response.headers.get('Authorization');
      if (!header) return false;
      setToken(header);
      return true;
    })
    .catch(() => false)
    .finally(() => { refreshing = null; });
  return refreshing;
}

// Envoltorio de fetch para la API: devuelve la Response o lanza AppError con un mensaje en gallego.
// Sin sesión las peticiones salen sin token y decide el servidor (las lecturas públicas responden,
// el resto da 401). Opciones propias: auth:false no envía token; retry:false no reintenta.
//
// Renovación del token: si está a punto de caducar se renueva antes de enviar. Si aun así llega
// un 401, se reintenta una sola vez: directamente si otra petición ya cambió el token mientras
// tanto, o tras renovarlo aquí. La sesión solo se cierra si el token guardado sigue siendo el que
// se envió; si es otro (se volvió a entrar mientras tanto), no se toca la sesión nueva.
async function apiFetch(path, options = {}){
  const {auth = true, retry = true, headers = {}, ...init} = options;
  if (auth && retry && token() && tokenExpired() && !(await refreshSession())) {
    sessionExpired();
    throw new AppError(MSG_EXPIRED, 401);
  }
  const sent = auth ? token() : null;
  const finalHeaders = {...headers};
  if (init.body != null && !(init.body instanceof FormData) && !finalHeaders['Content-Type']) finalHeaders['Content-Type'] = 'application/json';
  if (sent) finalHeaders.Authorization = 'Bearer ' + sent;
  let response;
  try {
    response = await fetch(API + path, {...init, headers: finalHeaders});
  } catch {
    throw new AppError(MSG_OFFLINE);
  }
  if (response.status === 401 && sent) {
    const renewed = (token() && token() !== sent) || (retry && await refreshSession());
    if (retry && renewed) return apiFetch(path, {...options, retry: false});
    if (token() === sent) sessionExpired();
    throw new AppError(MSG_EXPIRED, 401);
  }
  if (!response.ok) throw await problemFrom(response);
  return response;
}

async function api(path, options){
  const response = await apiFetch(path, options);
  const text = await response.text();
  if (!text) return null;
  return (response.headers.get('content-type') || '').includes('json') ? JSON.parse(text) : text;
}

// Elementos de una colección de la API. Las paginadas son HAL: {_embedded: {<rel>: […]}, page}, y
// el nombre de la relación cambia según el recurso (benches, valoraciones, users…), así que se
// toma la única que haya. Algunas rutas (favoritos, «me gusta», listas propias) devuelven un
// array JSON simple.
function collectionItems(data){
  if (!data) return [];
  if (data._embedded) return Object.values(data._embedded)[0] ?? [];
  return Array.isArray(data) ? data : [];
}

// Fotos y avatares: un <img src> no puede añadir la cabecera Authorization, así que se descargan
// con apiFetch (con el JWT si hay sesión) y se muestran desde una URL blob: local.
async function protectedImageUrl(path){
  const response = await apiFetch(path);
  return URL.createObjectURL(await response.blob());
}

function showBlobImage(image, url){
  image.addEventListener('load', () => URL.revokeObjectURL(url), {once:true});
  image.addEventListener('error', () => URL.revokeObjectURL(url), {once:true});
  image.src = url;
}

// Si la sesión cambió durante la descarga se descarta la imagen: podía ser de la cuenta anterior.
async function loadProtectedImage(image, path, fallback){
  const session = currentSession();
  try{
    const url = await protectedImageUrl(path);
    if (session !== currentSession()) {
      URL.revokeObjectURL(url);
      return;
    }
    showBlobImage(image, url);
  }catch{
    if (fallback && image.getAttribute('src') !== fallback) image.src = fallback;
  }
}

// --- Fotos de los bancos ---

// Banco sin foto (o que no carga): una de las 30 imágenes de /img, fija para cada ID.
// img13 es una ilustración, no una foto, así que se usa img23 en su lugar.
function fallbackImg(benchID){
  const image = (benchID - 1) % 30 + 1;
  return '/img/img' + (image === 13 ? 23 : image) + '.jpg';
}
function benchImagePath(bench){ return bench.photo && bench.photo.photoID ? '/photos/' + encodeURIComponent(bench.photo.photoID) + '/image' : null; }
function loadBenchImage(image, bench){
  image.addEventListener('error', () => {
    const fallback = fallbackImg(bench.benchID);
    if (image.getAttribute('src') !== fallback) image.src = fallback;
  }, {once:true});
  const path = benchImagePath(bench);
  if (path) loadProtectedImage(image, path, fallbackImg(bench.benchID));
  else image.src = fallbackImg(bench.benchID);
}
function createBenchThumbnail(bench, className){
  const photo = document.createElement('img');
  photo.alt = '';
  photo.loading = 'lazy';
  photo.decoding = 'async';
  photo.className = className;
  loadBenchImage(photo, bench);
  return photo;
}

// --- Fotos subidas por el usuario (alta de banco y avatar) ---

const IMAGE_TYPES = ['image/jpeg', 'image/png'];
const MAX_IMAGE_BYTES = 2 * 1024 * 1024;

function imageFileError(file){
  if (!IMAGE_TYPES.includes(file.type)) return 'A foto ten que ser JPG ou PNG.';
  if (file.size > MAX_IMAGE_BYTES) return 'A foto supera os 2 MB.';
  return '';
}

// Lee la imagen como data URL (POST /photos la recibe en Base64) y la decodifica para conocer sus
// dimensiones: así se avisa de una foto demasiado grande antes de subirla.
function readImageFile(file){
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new AppError('Non se puido ler a foto.'));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new AppError('O ficheiro non é unha imaxe válida.'));
      img.onload = () => resolve({
        data: reader.result,
        width: img.naturalWidth,
        height: img.naturalHeight,
        resolution: img.naturalWidth + 'x' + img.naturalHeight,
        contentType: file.type || 'image/jpeg',
        size: file.size
      });
      img.src = reader.result;
    };
    reader.readAsDataURL(file);
  });
}

// Posición del navegador para «Preto de min» y para el alta de bancos.
// Rechaza con un Error cuyo mensaje (en gallego) se puede mostrar directamente.
function locateUser(control){
  if (!navigator.geolocation) return Promise.reject(new Error('O teu navegador non permite obter a localización.'));
  setBusy(control, true);
  return new Promise((resolve, reject) => {
    navigator.geolocation.getCurrentPosition(
      position => resolve({lat: +position.coords.latitude.toFixed(6), lon: +position.coords.longitude.toFixed(6)}),
      error => reject(new Error(error.code === error.PERMISSION_DENIED
        ? 'Non deches permiso para usar a túa localización. Actívao no navegador.'
        : 'Non se puido obter a túa localización. Téntao de novo.')),
      {enableHighAccuracy: true, timeout: 10000, maximumAge: 60000}
    );
  }).finally(() => setBusy(control, false));
}

// --- Avisos, formularios y diálogos ---

let toastTimer = null;
// Aviso flotante (región aria-live) que se oculta solo; los errores duran algo más.
function msg(text, kind = 'error'){
  const box = document.getElementById('msg');
  clearTimeout(toastTimer);
  box.dataset.kind = kind;
  box.textContent = text || '';
  if (text) toastTimer = setTimeout(() => { box.textContent = ''; }, kind === 'error' ? 6000 : 4000);
}
document.getElementById('msg').addEventListener('click', () => msg(''));

const flashTimers = new WeakMap();
// Mensaje de estado dentro de un formulario o diálogo. Los de éxito se borran solos.
function flash(element, text, kind = 'error'){
  clearTimeout(flashTimers.get(element));
  element.textContent = text || '';
  element.classList.toggle('is-error', kind === 'error');
  element.classList.toggle('is-success', kind === 'success');
  element.classList.toggle('is-info', kind === 'info');
  if (text && kind === 'success') flashTimers.set(element, setTimeout(() => { element.textContent = ''; }, 5000));
}

function setBusy(button, busy){
  if (!button) return;
  button.disabled = busy;
  button.setAttribute('aria-busy', String(busy));
}

// Los mensajes de validación nativos salen en el idioma del navegador; se sustituyen por textos
// en gallego. Un error puesto a mano (customError) se respeta y se limpia al editar el campo.
function validityMessage(field){
  const v = field.validity;
  if (v.valueMissing) return field.type === 'file' ? 'Escolle un ficheiro.' : field.type === 'radio' ? 'Escolle unha opción.' : 'Completa este campo.';
  if (v.badInput) return 'Introduce un número válido.';
  if (v.rangeUnderflow) return 'O valor mínimo é ' + field.min + '.';
  if (v.rangeOverflow) return 'O valor máximo é ' + field.max + '.';
  if (v.stepMismatch) return 'Introduce un número enteiro.';
  if (v.tooShort) return 'Escribe polo menos ' + field.minLength + ' caracteres.';
  if (v.tooLong) return 'Escribe como máximo ' + field.maxLength + ' caracteres.';
  if (v.patternMismatch) return field.dataset.patternMessage || 'O formato non é válido.';
  if (v.typeMismatch) return 'O formato non é válido.';
  return '';
}
document.addEventListener('invalid', event => {
  const field = event.target;
  if (field.validity.customError) return;
  const message = validityMessage(field);
  if (message) field.setCustomValidity(message);
}, true);
for (const type of ['input', 'change']) {
  document.addEventListener(type, event => { if (event.target.setCustomValidity) event.target.setCustomValidity(''); }, true);
}
document.addEventListener('reset', event => {
  for (const field of event.target.elements) if (field.setCustomValidity) field.setCustomValidity('');
}, true);

function fieldError(field, message){
  field.setCustomValidity(message);
  field.reportValidity();
}

// Muestra un error de la API en un formulario: los errores por campo (ProblemDetail.errors, con
// claves como "benchOfReview.mark") se marcan en el campo de ese nombre y se listan en el estado.
function showFormError(form, status, error){
  let first = null;
  if (error instanceof AppError && error.errors) {
    for (const [name, text] of Object.entries(error.errors)) {
      const field = form.elements.namedItem(String(name).split('.').pop());
      if (field && field.setCustomValidity && typeof text === 'string') {
        field.setCustomValidity(text);
        first ??= field;
      }
    }
  }
  flash(status, errorText(error), 'error');
  if (first) first.reportValidity();
}

// Diálogos <dialog>: se cierran con Escape (nativo) y al pulsar fuera; el foco vuelve al
// elemento que los abrió. Un clic en el fondo llega con target === dialog, de ahí la comprobación.
const dialogReturnFocus = new WeakMap();
function openDialog(dialog){
  if (dialog.open) return;
  dialogReturnFocus.set(dialog, document.activeElement);
  dialog.showModal();
}
document.querySelectorAll('dialog').forEach(dialog => {
  dialog.addEventListener('click', event => {
    if (event.target !== dialog) return;
    const box = dialog.getBoundingClientRect();
    const outside = event.clientX < box.left || event.clientX > box.right || event.clientY < box.top || event.clientY > box.bottom;
    if (outside) dialog.close();
  });
  dialog.addEventListener('close', () => {
    const previous = dialogReturnFocus.get(dialog);
    dialogReturnFocus.delete(dialog);
    if (previous && previous.isConnected && typeof previous.focus === 'function') previous.focus();
  });
});

const confirmDialog = document.getElementById('confirmDialog');
// Confirmación propia en lugar de confirm(). Resuelve true si se pulsa el botón de aceptar.
function confirmAction(text, okLabel = 'Borrar', danger = true){
  if (confirmDialog.open) return Promise.resolve(false);
  document.getElementById('confirmText').textContent = text;
  const ok = document.getElementById('confirmOk');
  ok.textContent = okLabel;
  ok.className = 'button ' + (danger ? 'button-danger' : 'button-primary');
  confirmDialog.returnValue = '';
  openDialog(confirmDialog);
  return new Promise(resolve => confirmDialog.addEventListener('close', () => resolve(confirmDialog.returnValue === 'ok'), {once:true}));
}

function closeDialogs(){
  document.querySelectorAll('dialog[open]').forEach(dialog => dialog.close());
}

// --- Navegación anónima ---
// Sin cuenta se puede consultar el catálogo, las fichas y las listas públicas. Las acciones que
// necesitan sesión no se ocultan: al usarlas se explica por qué hace falta entrar y, tras entrar o
// registrarse, se vuelve a la ruta en la que se estaba (afterLoginPath, ver startSession en auth.js).

const loginPrompt = document.getElementById('loginPrompt');
let afterLoginPath = null;

// Devuelve true si hay sesión. Si no, abre el diálogo que ofrece entrar o crear cuenta.
function requireLogin(action){
  if (isLoggedIn()) return true;
  document.getElementById('loginPromptTitle').textContent = 'Inicia sesión para ' + action;
  loginPrompt.returnValue = '';
  openDialog(loginPrompt);
  return false;
}
loginPrompt.addEventListener('close', () => {
  const choice = loginPrompt.returnValue;
  if (choice !== 'login' && choice !== 'register') return;
  afterLoginPath = currentPath();
  navigate(choice === 'register' ? '/rexistro' : '/entrar');
});

// Bloque que sustituye a una sección que necesita sesión.
function authGate(title, text){
  const box = document.createElement('div');
  box.className = 'state';
  box.innerHTML = `<p class="state-title"></p><p></p>
    <div class="flex flex-wrap gap-2">
      <a href="#/entrar" class="button button-primary" data-gate="login">Entrar</a>
      <a href="#/rexistro" class="button button-quiet" data-gate="register">Crear conta</a>
    </div>`;
  box.querySelector('.state-title').textContent = title;
  box.querySelector('p:nth-child(2)').textContent = text;
  box.querySelectorAll('[data-gate]').forEach(link => link.addEventListener('click', () => { afterLoginPath = currentPath(); }));
  return box;
}

// Buscador con envío explícito; al vaciar el campo se vuelve a la lista completa sin pulsar Enter.
function bindSearchForm(formId, input, search){
  document.getElementById(formId).addEventListener('submit', event => {
    event.preventDefault();
    search(input.value.trim());
  });
  input.addEventListener('input', () => {
    if (!input.value.trim()) search('');
  });
}

// Estado de carga, vacío o de error dentro de un contenedor.
function showState(container, kind, title, text = ''){
  if (kind === 'loading') {
    const line = document.createElement('p');
    line.className = 'loading-line';
    line.textContent = title;
    container.replaceChildren(line);
    return;
  }
  const box = document.createElement('div');
  box.className = 'state' + (kind === 'error' ? ' is-error' : '');
  const heading = document.createElement('p');
  heading.className = 'state-title';
  heading.textContent = title;
  box.append(heading);
  if (text) {
    const body = document.createElement('p');
    body.textContent = text;
    box.append(body);
  }
  container.replaceChildren(box);
}

// Error al cargar una sección. Un 401 sin sesión significa que el servidor no la ofrece en modo
// anónimo: se invita a entrar en vez de mostrar un error.
function showLoadError(container, error, gateTitle, gateText){
  if (isAuthError(error) && !isLoggedIn()) container.replaceChildren(authGate(gateTitle, gateText));
  else showState(container, 'error', 'Non se puido cargar', errorText(error));
}

// --- Formato ---

function esc(value){ return String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;'}[c])); }
function countLabel(count, one, many){ return count + ' ' + (count === 1 ? one : many); }
function likesLabel(count){ return count === 1 ? 'A 1 persoa gústalle' : 'A ' + count + ' persoas gústalles'; }
// Nombre visible de una persona: el alias o, si no tiene, nombre y apellido.
function personName(person){ return person.nickname?.trim() || [person.name, person.lastName].filter(Boolean).join(' ').trim(); }
const MONTHS_GL = ['xaneiro','febreiro','marzo','abril','maio','xuño','xullo','agosto','setembro','outubro','novembro','decembro'];
// Sin toLocaleDateString: algunos navegadores no incluyen datos de gallego y caen al inglés.
function formatDate(value){
  const text = String(value || '');
  const date = /^\d{4}-\d{2}-\d{2}$/.test(text) ? new Date(text + 'T00:00:00') : text ? new Date(text) : null;
  if (!date || isNaN(date)) return text;
  return date.getDate() + ' de ' + MONTHS_GL[date.getMonth()] + ' de ' + date.getFullYear();
}
// Sin toLocaleString por el mismo motivo: una cifra decimal con coma.
function formatMark(value){ return (Math.round(Number(value) * 10) / 10).toFixed(1).replace('.', ','); }
function formatCoordinate(value){ return Number(value).toFixed(4); }

// Los tipos más habituales se guardan en inglés en la base de datos; se muestran en gallego.
const BENCH_TYPES = {wooden: 'Madeira', wood: 'Madeira', stone: 'Pedra', metal: 'Metal', concrete: 'Formigón'};
function typeLabel(type){ return BENCH_TYPES[String(type || '').trim().toLowerCase()] || type || 'Banco'; }
function benchName(bench){ return typeLabel(bench.type) + ' nº ' + bench.benchID; }
function benchPlaque(bench){ return 'Nº ' + bench.benchID; }

// --- Iconos SVG en línea (en el HTML: <svg data-icon="nombre">) ---

const ICONS = {
  plus: '<path d="M12 5v14M5 12h14"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
  heart: '<path d="M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z"/>',
  bookmark: '<path d="M6 4h12v16l-6-4-6 4z"/>',
  'list-plus': '<path d="M4 6h11M4 12h11M4 18h7M18 15v6M15 18h6"/>',
  trash: '<path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13"/>',
  pin: '<path d="M12 21s7-6.2 7-11.5A7 7 0 0 0 5 9.5C5 14.8 12 21 12 21z"/><circle cx="12" cy="9.5" r="2.5"/>',
  route: '<circle cx="6" cy="18" r="2.5"/><circle cx="18" cy="6" r="2.5"/><path d="M8.5 18H15a3.5 3.5 0 0 0 0-7H9a3.5 3.5 0 0 1 0-7h6.5"/>',
  locate: '<circle cx="12" cy="12" r="4"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3"/>',
  camera: '<path d="M4 8h3l2-3h6l2 3h3v11H4z"/><circle cx="12" cy="13" r="3.5"/>',
  grid: '<rect x="4" y="4" width="7" height="7" rx="1"/><rect x="13" y="4" width="7" height="7" rx="1"/><rect x="4" y="13" width="7" height="7" rx="1"/><rect x="13" y="13" width="7" height="7" rx="1"/>',
  map: '<path d="m3 6 6-2 6 2 6-2v14l-6 2-6-2-6 2z"/><path d="M9 4v14M15 6v14"/>',
  'chevron-left': '<path d="m15 5-7 7 7 7"/>',
  'arrow-up': '<path d="M12 19V5M5 12l7-7 7 7"/>',
  close: '<path d="M6 6l12 12M18 6 6 18"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>',
  moon: '<path d="M20 14.5A8 8 0 0 1 9.5 4 8 8 0 1 0 20 14.5z"/>',
  cloud: '<path d="M7 18h10a4 4 0 0 0 .5-8 6 6 0 0 0-11.3 1.5A3.3 3.3 0 0 0 7 18z"/>',
  'sun-low': '<path d="M3 18h18M7 18a5 5 0 0 1 10 0M12 8v2M5 11l1.4 1.4M19 11l-1.4 1.4"/>',
  edit: '<path d="M4 20h4L19 9l-4-4L4 16z"/>'
};
function icon(name){
  return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">${ICONS[name] || ''}</svg>`;
}
// Sustituye los <svg data-icon> vacíos del HTML por el icono correspondiente.
function hydrateIcons(root = document){
  root.querySelectorAll('svg[data-icon]').forEach(placeholder => {
    placeholder.outerHTML = icon(placeholder.dataset.icon);
  });
}
hydrateIcons();

// Selector de nota de 0 a 10. Los radios y sus etiquetas van como hermanos (input, label, input…)
// para que site.css (con :has(:checked) y :checked ~) rellene las tablas hasta la nota elegida.
// Cada llamada usa un prefijo de id nuevo porque puede haber varios selectores a la vez.
let markPickerCount = 0;
function fillMarkPicker(fieldset, value = null){
  const prefix = 'mark' + (++markPickerCount) + '-';
  fieldset.querySelectorAll('input, label').forEach(node => node.remove());
  for (let mark = 0; mark <= 10; mark++) {
    const input = document.createElement('input');
    input.type = 'radio';
    input.name = 'mark';
    input.value = String(mark);
    input.id = prefix + mark;
    input.required = true;
    input.checked = value === mark;
    const label = document.createElement('label');
    label.htmlFor = input.id;
    label.textContent = mark;
    label.title = mark + ' de 10';
    fieldset.append(input, label);
  }
}
