// maps.js: mapas de bancos, expuestos como window.BenchMaps.
//
// renderBenchMap(container, benches) marca bancos (cords "lat,lon") en un mapa y lo usan el
// catálogo, la ficha y las listas; renderLocationPicker es el selector de punto del alta de bancos.
// También genera los enlaces a Google Maps (ver el sitio y cómo llegar).
//
// Proveedor: Google Maps JavaScript API si el servidor tiene clave (GOOGLE_MAPS_API_KEY, que el
// cliente lee de GET /client-config); si no la hay, si el script no carga o si Google rechaza la
// clave, Leaflet + OpenStreetMap desde unpkg. Las dos librerías se cargan bajo demanda, solo la
// primera vez que se pinta un mapa. Se carga antes que core.js y va en una IIFE para no dejar
// variables globales salvo BenchMaps; las funciones de core.js (benchName, likesLabel) solo se
// usan al pintar, cuando ya están definidas.
(function () {
  const LEAFLET = 'https://unpkg.com/leaflet@1.9.4/dist/';
  // Subresource Integrity: el navegador rechaza los ficheros de la CDN si no son exactamente estos.
  const LEAFLET_JS_SRI = 'sha256-20nQCchB9co0qIjJZRGuk2/Z9VM+kNiyxNV1lvTlZBo=';
  const LEAFLET_CSS_SRI = 'sha256-p4NxAoJBhIIN+hmNHrzRCf9tD/miZyoHS5obTRR9BMY=';
  let configPromise = null;
  let googlePromise = null;
  let leafletPromise = null;
  let googleFailed = false;
  // Centro por defecto del selector: Santiago de Compostela.
  const DEFAULT_CENTER = {lat: 42.8782, lon: -8.5448};
  const PARK = '#133829';    // mismos colores que --park-strong y --lichen de site.css
  const LICHEN = '#e1a82b';
  // Google valida la clave después de pintar el mapa: si la rechaza (gm_authFailure), los mapas ya
  // pintados se quedan con un aviso de error. Por eso se guarda, por contenedor, cómo repintarlo
  // con Leaflet.
  const googleMaps = new Map();

  function parseBenchCords(cords) {
    const parts = String(cords ?? '').split(',');
    if (parts.length !== 2) return null;
    const lat = Number(parts[0].trim());
    const lon = Number(parts[1].trim());
    if (!parts[0].trim() || !parts[1].trim() || !Number.isFinite(lat) || !Number.isFinite(lon)
      || Math.abs(lat) > 90 || Math.abs(lon) > 180) return null;
    return {lat, lon};
  }

  // Enlaces universales de Google Maps (en el móvil abren la app). No necesitan clave.
  function googleMapsUrl(bench) {
    const point = parseBenchCords(bench?.cords);
    return point ? 'https://www.google.com/maps/search/?api=1&query=' + point.lat + ',' + point.lon : null;
  }

  function googleDirectionsUrl(bench) {
    const point = parseBenchCords(bench?.cords);
    return point ? 'https://www.google.com/maps/dir/?api=1&destination=' + point.lat + ',' + point.lon : null;
  }

  // Se pide una sola vez; si falla, se sigue sin clave (Leaflet).
  function loadConfig() {
    configPromise ??= fetch('/client-config')
      .then(response => response.ok ? response.json() : {})
      .catch(() => ({}));
    return configPromise;
  }

  function loadScript(src, integrity) {
    return new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.src = src;
      script.async = true;
      if (integrity) {
        script.integrity = integrity;
        script.crossOrigin = 'anonymous';
      }
      script.onload = resolve;
      script.onerror = () => { script.remove(); reject(new Error('Non se puido cargar ' + src)); };
      document.head.append(script);
    });
  }

  // Si falla la carga se olvida la promesa para poder reintentarlo en el siguiente mapa.
  function loadLeaflet() {
    if (window.L?.map) return Promise.resolve(window.L);
    leafletPromise ??= (() => {
      const css = document.createElement('link');
      css.rel = 'stylesheet';
      css.href = LEAFLET + 'leaflet.css';
      css.integrity = LEAFLET_CSS_SRI;
      css.crossOrigin = 'anonymous';
      document.head.append(css);
      return loadScript(LEAFLET + 'leaflet.js', LEAFLET_JS_SRI).then(() => window.L);
    })().catch(error => { leafletPromise = null; throw error; });
    return leafletPromise;
  }

  // El script de Google avisa de que está listo llamando a la función global indicada en callback.
  function loadGoogle(key) {
    if (window.google?.maps?.Map) return Promise.resolve(window.google.maps);
    googlePromise ??= new Promise((resolve, reject) => {
      window.__benchMapsReady = () => resolve(window.google.maps);
      // Google llama a esta función si la clave no es válida o no admite este dominio.
      window.gm_authFailure = () => {
        googleFailed = true;
        for (const renderAgain of googleMaps.values()) renderAgain().catch(() => {});
        googleMaps.clear();
      };
      loadScript('https://maps.googleapis.com/maps/api/js?key=' + encodeURIComponent(key)
        + '&callback=__benchMapsReady&loading=async&v=weekly').catch(reject);
    }).catch(error => { googlePromise = null; throw error; });
    return googlePromise;
  }

  // Contenido del globo de cada marcador. Con DOM y no innerHTML: el tipo lo escribe el usuario.
  function popupContent(bench, options) {
    const box = document.createElement('div');
    box.className = 'bench-map-popup';
    const title = document.createElement('strong');
    title.textContent = benchName(bench);
    const likes = document.createElement('span');
    likes.textContent = likesLabel(bench.likes ?? 0);
    const link = document.createElement('a');
    link.href = googleMapsUrl(bench);
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    link.textContent = 'Abrir en Google Maps';
    box.append(title, likes, link);
    if (options.onSelect) {
      const button = document.createElement('button');
      button.type = 'button';
      button.textContent = options.selectLabel || 'Ver o banco';
      button.addEventListener('click', () => options.onSelect(bench));
      box.append(button);
    }
    return box;
  }

  // Deja el contenedor vacío. _benchMap guarda el mapa Leaflet para poder destruirlo (y para que
  // bench-lists.js recalcule su tamaño al desplegar una lista).
  function reset(container) {
    container._benchMap?.remove?.();
    container._benchMap = null;
    googleMaps.delete(container);
    container.replaceChildren();
    container.classList.add('bench-map');
  }

  async function renderGoogle(container, points, options) {
    const maps = await loadGoogle(options.key);
    reset(container);
    const map = new maps.Map(container, {
      center: {lat: points[0].lat, lng: points[0].lon}, zoom: 15,
      mapTypeControl: false, streetViewControl: false, fullscreenControl: true
    });
    const bounds = new maps.LatLngBounds();
    const info = new maps.InfoWindow();
    for (const {bench, lat, lon} of points) {
      const marker = new maps.Marker({position: {lat, lng: lon}, map, title: benchName(bench)});
      marker.addListener('click', () => {
        info.setContent(popupContent(bench, options));
        info.open({anchor: marker, map});
      });
      bounds.extend({lat, lng: lon});
    }
    if (points.length > 1) map.fitBounds(bounds, 40);
    googleMaps.set(container, () => renderLeaflet(container, points, options));
    return {provider: 'google', map};
  }

  function addOsmTiles(L, map) {
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
    }).addTo(map);
  }

  function showMapError(container, text) {
    reset(container);
    const error = document.createElement('p');
    error.className = 'bench-map-empty';
    error.textContent = text;
    container.append(error);
  }

  async function renderLeaflet(container, points, options) {
    const L = await loadLeaflet();
    reset(container);
    // Sin zoom con la rueda: el mapa está dentro de páginas con scroll.
    const map = L.map(container, {scrollWheelZoom: false});
    container._benchMap = map;
    addOsmTiles(L, map);
    const markers = points.map(({bench, lat, lon}) => L.circleMarker([lat, lon], {
      radius: 9, weight: 3, color: PARK, fillColor: LICHEN, fillOpacity: 1
    }).bindTooltip(benchName(bench)).bindPopup(() => popupContent(bench, options)).addTo(map));
    if (points.length === 1) map.setView([points[0].lat, points[0].lon], 16);
    else map.fitBounds(L.featureGroup(markers).getBounds(), {padding: [24, 24], maxZoom: 17});
    return {provider: 'leaflet', map};
  }

  /**
   * Pinta los bancos en un contenedor (debe estar visible para que el mapa calcule su tamaño).
   * benches: [{benchID, cords: "lat,lon", type, likes}]; los que no tienen coordenadas válidas se omiten.
   * options.onSelect(bench) añade al globo de cada banco un botón con el texto options.selectLabel.
   * Devuelve {provider: 'google'|'leaflet', map} o null si no se pudo pintar ningún banco.
   */
  async function renderBenchMap(container, benches, options = {}) {
    const points = (benches || []).map(bench => ({bench, ...parseBenchCords(bench.cords)}))
      .filter(point => point.lat != null);
    if (!points.length) {
      showMapError(container, 'Non hai bancos con coordenadas para amosar no mapa.');
      return null;
    }
    reset(container);
    const config = await loadConfig();
    if (config.googleMapsApiKey && !googleFailed) {
      try {
        return await renderGoogle(container, points, {...options, key: config.googleMapsApiKey});
      } catch {
        // Google no cargó (red, bloqueador de contenido…): se sigue con Leaflet.
      }
    }
    try {
      return await renderLeaflet(container, points, options);
    } catch {
      showMapError(container, 'Non se puido cargar o mapa. Comproba a conexión.');
      return null;
    }
  }

  // --- Selector de ubicación (alta de un banco) ---
  // Las dos implementaciones comparten `state`: el punto elegido, pick() (clic o arrastre en el
  // mapa) e impl, con show() para mover el marcador y refresh() para recalcular el tamaño.

  const PIN_SVG = '<svg viewBox="0 0 34 44" aria-hidden="true"><path d="M17 43s15-13.6 15-25.5A15 15 0 0 0 2 17.5C2 29.4 17 43 17 43z" fill="' + PARK
    + '" stroke="#fff" stroke-width="2"/><circle cx="17" cy="17" r="6" fill="' + LICHEN + '"/></svg>';

  function round6(value) { return Math.round(value * 1e6) / 1e6; }

  async function googlePicker(container, state, key) {
    const maps = await loadGoogle(key);
    reset(container);
    const start = state.point || DEFAULT_CENTER;
    const map = new maps.Map(container, {
      center: {lat: start.lat, lng: start.lon}, zoom: state.point ? 17 : 14, clickableIcons: false,
      mapTypeControl: false, streetViewControl: false, fullscreenControl: false, draggableCursor: 'crosshair'
    });
    let marker = null;
    function show(point, pan) {
      const position = {lat: point.lat, lng: point.lon};
      if (!marker) {
        marker = new maps.Marker({position, map, draggable: true, title: 'Situación do banco'});
        marker.addListener('dragend', event => state.pick(event.latLng.lat(), event.latLng.lng()));
      } else marker.setPosition(position);
      if (pan) { map.panTo(position); if (map.getZoom() < 16) map.setZoom(17); }
    }
    map.addListener('click', event => state.pick(event.latLng.lat(), event.latLng.lng()));
    if (state.point) show(state.point, false);
    googleMaps.set(container, () => leafletPicker(container, state));
    // Google Maps se ajusta solo al tamaño del contenedor: refresh no tiene nada que hacer.
    state.impl = {show, refresh() {}};
  }

  async function leafletPicker(container, state) {
    const L = await loadLeaflet();
    reset(container);
    const start = state.point || DEFAULT_CENTER;
    const map = L.map(container, {scrollWheelZoom: true}).setView([start.lat, start.lon], state.point ? 17 : 14);
    container._benchMap = map;
    addOsmTiles(L, map);
    const pin = L.divIcon({className: 'picker-pin', html: PIN_SVG, iconSize: [34, 44], iconAnchor: [17, 43]});
    let marker = null;
    function show(point, pan) {
      if (!marker) {
        marker = L.marker([point.lat, point.lon], {icon: pin, draggable: true, keyboard: true, title: 'Situación do banco'}).addTo(map);
        marker.on('dragend', () => { const p = marker.getLatLng(); state.pick(p.lat, p.lng); });
      } else marker.setLatLng([point.lat, point.lon]);
      if (pan) map.setView([point.lat, point.lon], Math.max(map.getZoom(), 17));
    }
    map.on('click', event => state.pick(event.latlng.lat, event.latlng.lng));
    if (state.point) show(state.point, false);
    state.impl = {show, refresh: () => map.invalidateSize()};
  }

  /**
   * Mapa para elegir un punto: pulsar en el mapa o arrastrar el marcador llama a onPick({lat, lon})
   * con seis decimales. initial: {lat, lon} opcional. Devuelve {setPosition(lat, lon), refresh()}:
   * setPosition mueve el marcador sin llamar a onPick (p. ej. al escribir las coordenadas a mano).
   * El controlador se devuelve aunque el mapa no cargue: el formulario sigue sirviendo a mano.
   */
  async function renderLocationPicker(container, {onPick, initial} = {}) {
    const state = {point: initial || null, impl: null};
    state.pick = (lat, lon) => {
      state.point = {lat: round6(lat), lon: round6(lon)};
      state.impl?.show(state.point, false);
      onPick?.(state.point);
    };
    const controller = {
      setPosition(lat, lon) {
        state.point = {lat, lon};
        state.impl?.show(state.point, true);
      },
      refresh() { state.impl?.refresh(); }
    };
    reset(container);
    const config = await loadConfig();
    if (config.googleMapsApiKey && !googleFailed) {
      try {
        await googlePicker(container, state, config.googleMapsApiKey);
        return controller;
      } catch {
        // Google no cargó: se sigue con Leaflet.
      }
    }
    try {
      await leafletPicker(container, state);
    } catch {
      showMapError(container, 'Non se puido cargar o mapa. Escribe a latitude e a lonxitude a man.');
    }
    return controller;
  }

  window.BenchMaps = {renderBenchMap, renderLocationPicker, parseBenchCords, googleMapsUrl, googleDirectionsUrl};
})();
