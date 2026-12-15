// live-events.js: actividad en directo (GET /events, Server-Sent Events).
//
// Solo con sesión, porque el flujo exige el JWT. auth.js lo abre al entrar y lo cierra al salir.
// Cada evento actualiza lo que ya está pintado (nota media y «me gusta» de catalog.js, valoraciones
// de la ficha abierta en bench-detail.js) y, si lo hizo otra persona, muestra un aviso breve.

// EventSource no permite enviar la cabecera Authorization, así que el flujo se lee con fetch y el
// formato SSE se interpreta a mano. Devuelve una función que recibe trozos de texto tal como llegan
// de la red (pueden cortar una línea por la mitad) y llama a onEvent({event, data, id}) por cada
// evento completo. Sigue la especificación: una línea vacía cierra el evento, varias líneas data:
// se unen con \n y las que empiezan por ":" son comentarios.
function createSseParser(onEvent){
  let buffer = '', name = '', data = [], lastId = '';
  function line(text){
    if (text === '') {
      if (data.length) onEvent({event: name || 'message', data: data.join('\n'), id: lastId});
      name = '';
      data = [];
      return;
    }
    if (text.startsWith(':')) return; // comentario (latido del servidor para mantener la conexión)
    const colon = text.indexOf(':');
    const field = colon === -1 ? text : text.slice(0, colon);
    let value = colon === -1 ? '' : text.slice(colon + 1);
    if (value.startsWith(' ')) value = value.slice(1);
    if (field === 'event') name = value;
    else if (field === 'data') data.push(value);
    else if (field === 'id' && !value.includes('\0')) lastId = value;
  }
  return chunk => {
    buffer += chunk;
    let end;
    while ((end = buffer.search(/\r\n|\r|\n/)) !== -1) {
      // Un \r al final puede ser la mitad de un \r\n que llega en el siguiente trozo.
      if (buffer[end] === '\r' && end === buffer.length - 1) break;
      const text = buffer.slice(0, end);
      buffer = buffer.slice(end + (buffer.startsWith('\r\n', end) ? 2 : 1));
      line(text);
    }
  };
}

const LIVE_MIN_DELAY = 1000;
const LIVE_MAX_DELAY = 30000;
let liveController = null; // flujo abierto o conectándose (nunca hay más de uno)
let liveTimer = null;      // reconexión pendiente
let liveDelay = LIVE_MIN_DELAY;

function startLiveEvents(){
  if (liveController || liveTimer || !token()) return;
  connectLiveEvents();
}

function stopLiveEvents(){
  clearTimeout(liveTimer);
  liveTimer = null;
  if (liveController) liveController.abort();
  liveController = null;
  liveDelay = LIVE_MIN_DELAY;
  document.getElementById('activityFeed').replaceChildren();
}

// Reconexión con espera exponencial: 1 s, 2 s, 4 s… hasta 30 s. Vuelve a 1 s en cuanto llega un evento.
function scheduleLiveEvents(){
  if (liveTimer || liveController) return;
  const delay = liveDelay;
  liveDelay = Math.min(liveDelay * 2, LIVE_MAX_DELAY);
  liveTimer = setTimeout(() => {
    liveTimer = null;
    startLiveEvents();
  }, delay);
}

// Abre el flujo y lo lee hasta que se cierre. Un 401 al conectar (token caducado) se reintenta
// una sola vez tras renovar la sesión. Si el flujo se corta por cualquier otro motivo se programa
// una reconexión; si se canceló (stopLiveEvents) o hay otro flujo más nuevo, no se hace nada.
async function connectLiveEvents(){
  const controller = new AbortController();
  liveController = controller;
  const active = () => liveController === controller && !controller.signal.aborted;
  let authRetried = false;
  try{
    for (;;) {
      // Siempre con el token actual: el servidor solo lo comprueba al conectar.
      const sent = token();
      if (!sent) { liveController = null; return; }
      const response = await fetch(API + '/events', {
        headers: {Accept: 'text/event-stream', Authorization: 'Bearer ' + sent},
        cache: 'no-store',
        signal: controller.signal
      });
      if (response.status === 401) {
        response.body?.cancel().catch(() => {});
        const renewed = !authRetried && ((token() && token() !== sent) || await refreshSession());
        if (!active()) return;
        // Sin sesión válida no se reintenta: la siguiente petición a la API cerrará la sesión.
        if (!renewed) { liveController = null; return; }
        authRetried = true;
        continue;
      }
      if (!response.ok || !response.body) throw new Error('GET /events: ' + response.status);
      const reader = response.body.getReader();
      const decoder = new TextDecoder();
      const feed = createSseParser(event => {
        liveDelay = LIVE_MIN_DELAY;
        try { handleLiveEvent(event); } catch (error) { console.error(error); }
      });
      for (;;) {
        const {done, value} = await reader.read();
        if (done || !active()) break;
        feed(decoder.decode(value, {stream: true}));
      }
      break;
    }
  }catch(error){
    if (active()) console.debug('Fluxo de actividade desconectado', error);
  }
  if (!active()) return;
  // El servidor cerró el flujo (p. ej. por tiempo agotado) o falló la conexión: reconectar.
  liveController = null;
  scheduleLiveEvents();
}

// Los nombres de evento los define LiveEventBroadcaster en el servidor.
function handleLiveEvent({event, data}){
  let info;
  try { info = JSON.parse(data); } catch { return; }
  if (!info || typeof info !== 'object') return;
  if (event === 'conectado') {
    console.debug('Actividade en directo conectada', info.userID);
    return;
  }
  const benchID = Number(info.benchID);
  if (!Number.isInteger(benchID)) return;
  const user = typeof info.userID === 'string' ? info.userID : '';
  // Las acciones propias ya se pintaron al hacerlas: ni se avisan ni se repintan los «me gusta».
  const other = Boolean(user) && user !== currentUserID();
  const who = '@' + user;
  switch (event) {
    case 'media-actualizada':
      benchStats.set(benchID, {averageMark: info.averageMark, reviewCount: info.reviewCount});
      document.querySelectorAll(`[data-rating-bench="${benchID}"]`).forEach(element => paintRating(element, info));
      break;
    case 'like':
      if (!other) break;
      if (Number.isInteger(info.likes)) updateLiveLikes(benchID, info.likes);
      showActivity(info.liked === false ? `${who} quitou o gústame do banco nº ${benchID}` : `A ${who} gustoulle o banco nº ${benchID}`, benchID);
      break;
    case 'banco-creado':
      if (other) showActivity(`${who} engadiu o banco nº ${benchID}` + (info.type ? ` (${typeLabel(info.type)})` : ''), benchID);
      break;
    case 'valoracion-creada':
    case 'valoracion-modificada':
    case 'valoracion-borrada':
      if (!other) break;
      showActivity(event === 'valoracion-creada' ? `${who} deulle un ${info.mark} ao banco nº ${benchID}`
        : event === 'valoracion-modificada' ? `${who} cambiou a súa nota do banco nº ${benchID} a un ${info.mark}`
        : `${who} borrou unha valoración do banco nº ${benchID}`, benchID);
      refreshOpenReviews(benchID);
      break;
  }
}

// Actualiza el contador de «me gusta» sin tocar el estado propio (aria-pressed) ni los botones
// que tienen una petición en curso.
function updateLiveLikes(benchID, likes){
  const known = knownBenches.get(benchID);
  if (known) known.likes = likes;
  document.querySelectorAll(`[data-like-bench="${benchID}"]`).forEach(button => {
    if (button.getAttribute('aria-busy') !== 'true') paintLike(button, button.getAttribute('aria-pressed') === 'true', likes);
  });
}

// Avisos de actividad de otras personas: como mucho 4 a la vez y se ocultan solos a los 6 s.
// Al pulsarlos se abre el banco.
function showActivity(text, benchID){
  const feed = document.getElementById('activityFeed');
  const item = document.createElement('p');
  item.className = 'activity-item';
  item.textContent = text;
  item.title = 'Ver o banco nº ' + benchID;
  item.addEventListener('click', () => {
    item.remove();
    navigate('/banco/' + benchID);
  });
  feed.append(item);
  while (feed.children.length > 4) feed.firstElementChild.remove();
  setTimeout(() => item.remove(), 6000);
}
