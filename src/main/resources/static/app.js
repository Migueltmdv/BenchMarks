// app.js: enrutado, tema y arranque. Se carga el último, cuando todas las vistas ya están definidas.
//
// La aplicación es de una sola página con rutas en el hash (#/banco/3, #/listas…), así el servidor
// solo tiene que servir index.html. Cada ruta muestra su <section data-view> y llama a la función
// de entrada de su módulo, que carga los datos.

const ROUTES = [
  {pattern: /^\/$/, view: 'catalog', nav: 'catalog', title: 'Bancos', enter: () => loadBenches()},
  {pattern: /^\/banco\/(\d+)$/, view: 'bench', nav: 'catalog', title: 'Banco', enter: ([id]) => enterBenchView(Number(id))},
  {pattern: /^\/novo-banco$/, view: 'newBench', nav: 'newBench', title: 'Novo banco', enter: () => enterNewBench()},
  {pattern: /^\/favoritos$/, view: 'favorites', nav: 'favorites', title: 'Favoritos', enter: () => loadFavorites()},
  {pattern: /^\/listas$/, view: 'lists', nav: 'lists', title: 'Listas', enter: () => loadLists()},
  {pattern: /^\/persoas$/, view: 'people', nav: 'people', title: 'Persoas', enter: () => loadUserSearch(0, document.getElementById('peopleQuery').value.trim())},
  {pattern: /^\/perfil$/, view: 'profile', nav: 'profile', title: 'O meu perfil', enter: () => enterProfile()},
  {pattern: /^\/entrar$/, view: 'login', nav: null, title: 'Entrar', enter: () => enterLogin(false)},
  {pattern: /^\/rexistro$/, view: 'login', nav: null, title: 'Crear conta', enter: () => enterLogin(true)}
];
let currentRoute = null;

function currentPath(){ return location.hash.replace(/^#/, '') || '/'; }

// Va a una ruta. Si ya se está en ella, se vuelve a pintar (p. ej. para recargar los datos).
function navigate(path){
  if (currentPath() === path) renderRoute();
  else location.hash = '#' + path;
}

// Las rutas desconocidas llevan al catálogo. Al salir de una ficha (o pasar a otra) se avisa a
// bench-detail.js para que descarte sus peticiones pendientes.
function renderRoute(){
  const path = currentPath();
  let route = ROUTES.find(candidate => candidate.pattern.test(path));
  if (!route) {
    history.replaceState(null, '', '#/');
    route = ROUTES[0];
  }
  const params = route.pattern.exec(currentPath()).slice(1);
  const previous = currentRoute;
  if (previous?.view === 'bench' && (route.view !== 'bench' || params[0] !== previous.params?.[0])) leaveBenchView();
  // Un diálogo abierto pertenece a la vista anterior (p. ej. al volver atrás con el aviso de
  // «Inicia sesión» abierto); se cierra antes de pintar la nueva, que puede abrir el suyo.
  closeDialogs();
  currentRoute = {...route, params};

  document.querySelectorAll('[data-view]').forEach(view => view.classList.toggle('hidden', view.dataset.view !== route.view));
  document.querySelectorAll('[data-nav]').forEach(link => {
    if (link.dataset.nav === route.nav) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
  });
  document.title = route.title + ' · BenchMarks';
  // Los avisos de error eran de la vista anterior; los de éxito (p. ej. «Banco publicado») se quedan.
  if (document.getElementById('msg').dataset.kind === 'error') msg('');
  if (previous) {
    window.scrollTo({top: 0});
    // Lleva el foco al título de la nueva vista para los lectores de pantalla.
    const heading = document.querySelector(`[data-view="${route.view}"] h1[tabindex]`);
    if (heading && route.view !== 'login') heading.focus({preventScroll: true});
  }
  route.enter(params);
}
window.addEventListener('hashchange', renderRoute);

// --- Tema ---

const themeToggle = document.getElementById('themeToggle');
function applyTheme(dark){
  document.documentElement.classList.toggle('dark', dark);
  themeToggle.innerHTML = icon(dark ? 'sun' : 'moon');
  themeToggle.setAttribute('aria-pressed', String(dark));
  themeToggle.title = dark ? 'Cambiar ao tema claro' : 'Cambiar ao tema escuro';
}
applyTheme(document.documentElement.classList.contains('dark'));
themeToggle.addEventListener('click', () => {
  const dark = !document.documentElement.classList.contains('dark');
  localStorage.setItem('theme', dark ? 'dark' : 'light');
  applyTheme(dark);
});

// --- Botón de volver arriba ---

const scrollTopBtn = document.getElementById('scrollTopBtn');
window.addEventListener('scroll', () => scrollTopBtn.classList.toggle('hidden', window.scrollY < 400), {passive: true});
scrollTopBtn.addEventListener('click', () => {
  window.scrollTo({top: 0, behavior: 'smooth'});
  document.getElementById('main').focus({preventScroll: true});
});

// --- Arranque ---
// Se confía en el token guardado (si caducó, la primera petición intenta renovarlo) y, si se vuelve
// de Google (?google=…), se completa ese acceso. El parámetro se lee antes de que
// configureGoogleLogin lo borre de la URL.

const googleResult = new URLSearchParams(location.search).get('google');
renderAccount();
if (isLoggedIn()) startLiveEvents();
renderRoute();
configureGoogleLogin(googleResult);
