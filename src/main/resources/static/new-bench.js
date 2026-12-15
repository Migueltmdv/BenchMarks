// new-bench.js: alta de un banco (#/novo-banco).
//
// Formulario con selector de punto en el mapa (BenchMaps.renderLocationPicker, sincronizado con
// los campos de latitud y longitud), tipo y foto. La API recibe la foto por separado: primero
// POST /photos (en Base64) y después POST /benches con el photoID devuelto. Al terminar se abre la
// ficha del banco nuevo (bench-detail.js). Solo con sesión; sin ella se muestra el aviso de entrar.

const benchForm = document.getElementById('benchForm');
const benchFormMsg = document.getElementById('benchFormMsg');
const benchLat = document.getElementById('benchLat');
const benchLon = document.getElementById('benchLon');
const benchTypeInput = document.getElementById('benchType');
const benchPhoto = document.getElementById('benchPhoto');
const benchPhotoPreview = document.getElementById('benchPhotoPreview');
const benchDropzone = document.getElementById('benchDropzone');
const benchPickerContainer = document.getElementById('benchPicker');
let locationPicker = null;

// --- Errores por campo ---
// Este formulario no usa showFormError (core.js) porque sus errores llegan de dos peticiones con
// nombres distintos: POST /benches usa "cords", "type", "photo" o "photo.photoID", y POST /photos
// usa "data", "size", "contentType" y "resolution". Todos se reparten entre los tres campos.
const FIELD_OF_ERROR = {cords: 'cords', type: 'type', photo: 'photo', photoid: 'photo', data: 'photo', size: 'photo', contenttype: 'photo', resolution: 'photo'};
const FIELD_INPUTS = {cords: [benchLat, benchLon], type: [benchTypeInput], photo: [benchPhoto]};

function setFieldError(field, text){
  const box = benchForm.querySelector(`[data-error-for="${field}"]`);
  box.textContent = text || '';
  FIELD_INPUTS[field].forEach(input => {
    if (text) input.setAttribute('aria-invalid', 'true');
    else input.removeAttribute('aria-invalid');
  });
}
function clearFieldErrors(){ Object.keys(FIELD_INPUTS).forEach(field => setFieldError(field, '')); }

// Muestra los errores de la API bajo cada campo. Devuelve true si alguno encajó.
function showBenchFieldErrors(error){
  if (!(error instanceof AppError) || !error.errors) return false;
  let first = null;
  for (const [name, text] of Object.entries(error.errors)) {
    const field = FIELD_OF_ERROR[String(name).split('.').pop().toLowerCase()];
    if (!field || typeof text !== 'string') continue;
    setFieldError(field, text);
    first ??= FIELD_INPUTS[field][0];
  }
  first?.focus();
  return Boolean(first);
}

// --- Coordenadas: mapa y campos sincronizados ---
// Escribir en los campos mueve el marcador sin disparar onPick; pulsar o arrastrar en el mapa
// rellena los campos. Se admite coma decimal.

function readCoordinates(){
  const lat = benchLat.value.trim().replace(',', '.');
  const lon = benchLon.value.trim().replace(',', '.');
  return BenchMaps.parseBenchCords(lat + ',' + lon);
}

function writeCoordinates({lat, lon}){
  benchLat.value = lat;
  benchLon.value = lon;
  setFieldError('cords', '');
}

for (const input of [benchLat, benchLon]) {
  input.addEventListener('input', () => {
    const point = readCoordinates();
    if (point) {
      setFieldError('cords', '');
      locationPicker?.setPosition(point.lat, point.lon);
    }
  });
}

document.getElementById('useMyLocation').addEventListener('click', event => {
  locateUser(event.currentTarget).then(point => {
    writeCoordinates(point);
    locationPicker?.setPosition(point.lat, point.lon);
  }).catch(error => setFieldError('cords', error.message));
});

// --- Tipo: botones con los tipos habituales y campo libre ---

const typeChips = [...document.querySelectorAll('#benchTypeChips [data-type]')];
function paintTypeChips(){
  const value = benchTypeInput.value.trim().toLowerCase();
  typeChips.forEach(chip => chip.setAttribute('aria-pressed', String(chip.dataset.type.toLowerCase() === value)));
}
typeChips.forEach(chip => chip.addEventListener('click', () => {
  benchTypeInput.value = chip.dataset.type;
  setFieldError('type', '');
  paintTypeChips();
}));
benchTypeInput.addEventListener('input', () => {
  setFieldError('type', '');
  paintTypeChips();
});

// --- Foto ---

function resetBenchPhoto(){
  benchPhoto.value = '';
  if (benchPhotoPreview.src) URL.revokeObjectURL(benchPhotoPreview.src);
  benchPhotoPreview.classList.add('hidden');
  benchPhotoPreview.removeAttribute('src');
  benchDropzone.classList.remove('has-photo');
}

benchPhoto.addEventListener('change', () => {
  const file = benchPhoto.files && benchPhoto.files[0];
  const error = file ? imageFileError(file) : '';
  if (!file || error) {
    resetBenchPhoto();
    setFieldError('photo', error);
    return;
  }
  setFieldError('photo', '');
  if (benchPhotoPreview.src) URL.revokeObjectURL(benchPhotoPreview.src);
  benchPhotoPreview.src = URL.createObjectURL(file);
  benchPhotoPreview.classList.remove('hidden');
  benchDropzone.classList.add('has-photo');
});
for (const type of ['dragenter', 'dragover']) benchDropzone.addEventListener(type, () => benchDropzone.classList.add('is-dragging'));
for (const type of ['dragleave', 'drop']) benchDropzone.addEventListener(type, () => benchDropzone.classList.remove('is-dragging'));

// --- Vista ---

function resetNewBenchForm(){
  benchForm.reset();
  locationPicker = null;   // el siguiente alta empieza con un mapa nuevo, sin el marcador anterior
  resetBenchPhoto();
  clearFieldErrors();
  paintTypeChips();
  flash(benchFormMsg, '');
}

// El mapa se crea la primera vez que se entra (necesita el contenedor visible para medirse);
// en las siguientes solo se recalcula su tamaño.
async function enterNewBench(){
  const logged = isLoggedIn();
  benchForm.classList.toggle('hidden', !logged);
  const gate = document.getElementById('newBenchGate');
  gate.classList.toggle('hidden', logged);
  if (!logged) {
    gate.replaceChildren(authGate('Inicia sesión para engadir un banco', 'Así o banco queda ao teu nome e podes editalo ou borralo despois.'));
    return;
  }
  if (locationPicker) {
    locationPicker.refresh();
    return;
  }
  locationPicker = await BenchMaps.renderLocationPicker(benchPickerContainer, {
    initial: readCoordinates(),
    onPick: writeCoordinates
  });
}

benchForm.addEventListener('submit', async event => {
  event.preventDefault();
  if (!requireLogin('engadir un banco')) return;
  clearFieldErrors();
  flash(benchFormMsg, '');
  const point = readCoordinates();
  const type = benchTypeInput.value.trim();
  const file = benchPhoto.files[0];
  if (!point) setFieldError('cords', 'Marca o banco no mapa ou escribe unha latitude (de -90 a 90) e unha lonxitude (de -180 a 180).');
  if (!type) setFieldError('type', 'Escolle ou escribe de que é o banco.');
  if (!file) setFieldError('photo', 'Escolle unha foto do banco.');
  else if (imageFileError(file)) setFieldError('photo', imageFileError(file));
  const firstInvalid = benchForm.querySelector('[aria-invalid]');
  if (firstInvalid) {
    firstInvalid.focus();
    return;
  }
  const button = benchForm.querySelector('[type="submit"]');
  setBusy(button, true);
  flash(benchFormMsg, 'Subindo a foto…', 'info');
  try{
    const img = await readImageFile(file);
    // Mismo límite que POST /photos: así se avisa sin llegar a subir la foto.
    if (img.width > 4096 || img.height > 4096) {
      setFieldError('photo', 'A foto non pode superar os 4096 × 4096 píxeles.');
      flash(benchFormMsg, '');
      return;
    }
    const photo = await api('/photos', {method:'POST', body:JSON.stringify({resolution:img.resolution, size:img.size, contentType:img.contentType, data:img.data})});
    flash(benchFormMsg, 'Publicando o banco…', 'info');
    const bench = await api('/benches', {method:'POST', body:JSON.stringify({cords: point.lat + ',' + point.lon, type, photo:{photoID:photo.photoID}})});
    resetNewBenchForm();
    msg('Banco publicado. Grazas por engadilo!', 'success');
    openBench(bench);
  }catch(err){
    if (showBenchFieldErrors(err)) flash(benchFormMsg, err.message, 'error');
    else flash(benchFormMsg, errorText(err), 'error');
  }finally{
    setBusy(button, false);
  }
});
