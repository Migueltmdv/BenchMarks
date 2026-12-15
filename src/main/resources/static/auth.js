// auth.js: entrar, registrarse, acceso con Google y ciclo de vida de la sesión.
//
// startSession/endSession son el único sitio donde empieza y acaba una sesión: avanzan el contador
// de sesión de core.js (para descartar respuestas viejas), abren o cierran la actividad en directo
// (live-events.js) y limpian el estado de las demás vistas. El token lo guarda core.js; aquí solo
// se obtiene de la cabecera Authorization de /auth/login o /auth/google/complete.

const loginForm = document.getElementById('loginForm');
const registerForm = document.getElementById('registerForm');
const loginMsg = document.getElementById('loginMsg');
const googleSignIn = document.getElementById('googleSignIn');
const googleSignInBlock = document.getElementById('googleSignInBlock');
const googleSignup = document.getElementById('googleSignup');
const linkGoogle = document.getElementById('linkGoogle');
let googleEnabled = false;
let googleSignupActive = false;

// --- Ciclo de la sesión ---

// Pinta la cabecera según haya sesión o no.
function renderAccount(){
  const logged = isLoggedIn();
  document.getElementById('accountChip').classList.toggle('hidden', !logged);
  document.getElementById('logoutBtn').classList.toggle('hidden', !logged);
  document.getElementById('signInLink').classList.toggle('hidden', logged);
  const userId = currentUserID();
  document.getElementById('whoami').textContent = logged ? '@' + userId : '';
  if (logged) {
    putAvatar(document.getElementById('accountAvatar'), {userID: userId});
    loadAccountAvatar();
  }
}

// Después de entrar: actualiza la cabecera, abre la actividad en directo y vuelve a la ruta desde
// la que se pidió entrar (afterLoginPath), salvo que fuera la propia pantalla de acceso.
function startSession(){
  sessionEpoch++;
  renderAccount();
  startLiveEvents();
  flash(loginMsg, '');
  const target = afterLoginPath && !/^\/(entrar|rexistro)$/.test(afterLoginPath) ? afterLoginPath : '/';
  afterLoginPath = null;
  navigate(target);
}

// Cierra la sesión en el cliente: descarta respuestas pendientes y borra los datos de la cuenta
// anterior de todas las vistas.
function endSession(){
  clearToken();
  sessionEpoch++;
  stopLiveEvents();
  closeDialogs();
  resetCatalogState();
  document.querySelectorAll('main form').forEach(form => form.reset());
  resetNewBenchForm();
  renderAccount();
}

// El token caducó y no se pudo renovar: se sigue navegando como visitante en la misma ruta.
function sessionExpired(){
  endSession();
  renderRoute();
  msg(MSG_EXPIRED);
}

async function logIn(userID, password){
  const response = await apiFetch('/auth/login', {method:'POST', auth:false, body:JSON.stringify({userID, password})});
  const header = response.headers.get('Authorization');
  if (!header) throw new AppError('Non se puido iniciar sesión. Téntao de novo.');
  setToken(header);
  startSession();
}

document.getElementById('logoutBtn').addEventListener('click', async event => {
  const button = event.currentTarget;
  setBusy(button, true);
  const current = token();
  try{
    // Token a mano y sin reintento: si ha caducado no tiene sentido renovarlo solo para salir.
    await apiFetch('/auth/logout', {method:'POST', auth:false, headers: current ? {Authorization:'Bearer ' + current} : {}});
  }catch{ /* la sesión se cierra igualmente en el cliente */ }
  setBusy(button, false);
  endSession();
  msg('Pechaches a sesión.', 'success');
  navigate('/');
});

// En el móvil el botón de la cabecera se oculta: el perfil tiene el suyo.
document.getElementById('profileLogout').addEventListener('click', () => document.getElementById('logoutBtn').click());

// --- Vista de acceso ---

function selectAuthForm(register){
  loginForm.classList.toggle('hidden', register);
  registerForm.classList.toggle('hidden', !register);
  document.getElementById('tabLogin').setAttribute('aria-pressed', String(!register));
  document.getElementById('tabRegister').setAttribute('aria-pressed', String(register));
  document.getElementById('authTitle').textContent = register ? 'Crea a túa conta' : 'Entra na túa conta';
  flash(loginMsg, '');
}
document.getElementById('tabLogin').addEventListener('click', () => navigate('/entrar'));
document.getElementById('tabRegister').addEventListener('click', () => navigate('/rexistro'));

// Ruta /entrar o /rexistro. Con sesión abierta no tiene sentido: se va al catálogo. Mientras se
// completa un alta con Google no se toca el formulario.
function enterLogin(register, message = ''){
  if (isLoggedIn()) { navigate('/'); return; }
  if (googleSignupActive) return;
  document.getElementById('authSwitch').classList.remove('hidden');
  googleSignup.classList.add('hidden');
  googleSignInBlock.classList.toggle('hidden', !googleEnabled);
  selectAuthForm(register);
  if (message) flash(loginMsg, message, 'error');
  document.getElementById(register ? 'rUsername' : 'username').focus();
}

loginForm.addEventListener('submit', async event => {
  event.preventDefault();
  const button = loginForm.querySelector('[type="submit"]');
  const password = document.getElementById('password');
  setBusy(button, true);
  flash(loginMsg, '');
  try{
    await logIn(document.getElementById('username').value.trim(), password.value);
    loginForm.reset();
  }catch(err){
    flash(loginMsg, err.status === 401 ? 'Usuario ou contrasinal incorrectos.' : errorText(err), 'error');
    password.value = '';
    password.focus();
  }finally{
    setBusy(button, false);
  }
});

// Aviso en vivo de los requisitos de la contraseña en el registro.
const passwordHint = document.getElementById('rPasswordHint');
const passwordHintText = passwordHint.textContent;
function paintPasswordHint(value){
  const error = value ? validatePassword(value) : '';
  passwordHint.textContent = value ? (error || 'O contrasinal cumpre os requisitos.') : passwordHintText;
  passwordHint.classList.toggle('field-error', Boolean(error));
  passwordHint.classList.toggle('form-message', Boolean(value && !error));
  passwordHint.classList.toggle('is-success', Boolean(value && !error));
}
document.getElementById('rPassword').addEventListener('input', event => paintPasswordHint(event.target.value));
registerForm.addEventListener('reset', () => paintPasswordHint(''));

registerForm.addEventListener('submit', async event => {
  event.preventDefault();
  const userID = document.getElementById('rUsername').value.trim();
  const name = document.getElementById('rName').value.trim();
  const passwordField = document.getElementById('rPassword');
  const password = passwordField.value;
  const passwordError = validatePassword(password);
  if (passwordError) { fieldError(passwordField, passwordError); return; }
  const button = registerForm.querySelector('[type="submit"]');
  setBusy(button, true);
  flash(loginMsg, '');
  try{
    await api('/auth/register', {method:'POST', auth:false, body:JSON.stringify({userID, name, password})});
  }catch(err){
    if (err.status === 409) err.errors = {userID: err.message};
    showFormError(registerForm, loginMsg, err);
    setBusy(button, false);
    return;
  }
  // La cuenta ya existe aunque falle el login automático: en ese caso se manda a entrar a mano.
  try{
    await logIn(userID, password);
    registerForm.reset();
    msg('Conta creada. Xa podes valorar bancos, @' + userID + '.', 'success');
  }catch{
    registerForm.reset();
    navigate('/entrar');
    document.getElementById('username').value = userID;
    flash(loginMsg, 'Conta creada. Entra cos teus datos.', 'success');
    document.getElementById('password').focus();
  }finally{
    setBusy(button, false);
  }
});

// --- Google ---
// El enlace «Entrar con Google» va a /oauth2/authorization/google (Spring Security). Al volver,
// el servidor redirige a /?google=verified y deja la identidad verificada en un flowToken que se
// consulta con GET /auth/google/status. Con ese flowToken se entra (cuenta ya vinculada), se crea
// una cuenta nueva eligiendo nombre de usuario o se vincula Google a la cuenta abierta.
// Como la página se recarga al volver de Google, la intención de vincular se guarda en
// sessionStorage antes de salir.

googleSignIn.addEventListener('click', () => sessionStorage.removeItem('linkGoogleUser'));
linkGoogle.addEventListener('click', () => {
  sessionStorage.setItem('linkGoogleUser', currentUserID());
  window.location.assign(googleSignIn.href);
});

function showGoogleSignup(flowToken){
  googleSignupActive = true;
  navigate('/entrar');
  document.getElementById('authTitle').textContent = 'Crea a túa conta con Google';
  document.getElementById('authSwitch').classList.add('hidden');
  loginForm.classList.add('hidden');
  registerForm.classList.add('hidden');
  googleSignInBlock.classList.add('hidden');
  googleSignup.classList.remove('hidden');
  const username = document.getElementById('googleUsername');
  username.focus();
  googleSignup.onsubmit = async event => {
    event.preventDefault();
    const button = googleSignup.querySelector('[type=submit]');
    setBusy(button, true);
    try { await finishGoogleLogin(flowToken, username.value.trim()); }
    catch (error) { showFormError(googleSignup, loginMsg, error); }
    finally { setBusy(button, false); }
  };
}

async function finishGoogleLogin(flowToken, userID){
  const response = await apiFetch('/auth/google/complete', {method:'POST', auth:false, body:JSON.stringify({flowToken, userID})});
  const authorization = response.headers.get('Authorization');
  if (!authorization) throw new AppError(MSG_SERVER);
  setToken(authorization);
  googleSignupActive = false;
  startSession();
}

// Comprueba si el acceso con Google está activo (oculta los botones si no) y, al volver de Google
// (?google=…), termina el flujo que corresponda.
async function configureGoogleLogin(result){
  let linkUser;
  if (result !== null) {
    const url = new URL(window.location.href);
    url.searchParams.delete('google');
    history.replaceState(null, '', url);
    linkUser = sessionStorage.getItem('linkGoogleUser');
    sessionStorage.removeItem('linkGoogleUser');
  }
  try {
    const status = await api('/auth/google/status', {auth:false});
    googleEnabled = status.enabled;
    googleSignInBlock.classList.toggle('hidden', !googleEnabled || googleSignupActive);
    linkGoogle.classList.toggle('hidden', !googleEnabled);
    if (result === null) return;
    if (result !== 'verified' || !status.flowToken) {
      throw new AppError('Non se puido completar o acceso con Google. Téntao de novo.');
    }
    if (linkUser) {
      if (currentUserID() !== linkUser) throw new AppError('Entra na conta de BenchMarks que queres vincular.');
      navigate('/perfil');
      if (await confirmAction('Queres vincular a conta de Google que acabas de verificar?', 'Vincular Google', false)) {
        await api('/auth/google/link', {method:'POST', body:JSON.stringify({flowToken:status.flowToken, userID:linkUser})});
        msg('Conta de Google vinculada.', 'success');
      }
    } else if (status.registered) {
      await finishGoogleLogin(status.flowToken);
    } else {
      showGoogleSignup(status.flowToken);
    }
  } catch (error) {
    if (result === null) return;
    if (isLoggedIn()) msg(errorText(error));
    else {
      navigate('/entrar');
      flash(loginMsg, errorText(error));
    }
  }
}
