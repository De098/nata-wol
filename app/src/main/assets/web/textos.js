/* Encendido: los textos de la página, en castellano (es) e inglés británico (en).
   Idioma: según el del móvil (el WebView sigue al sistema). Castellano si es es, ca, gl o eu (cualquier región);
   inglés en cualquier otro caso. Como Android al elegir res/values-*, se recorre la lista de idiomas del móvil y se
   toma el primero que sea de esos o inglés.
   Uso: tr("clave", ...huecos). Un texto es una cadena con {0}, {1}… o una función (para plurales y números). */
"use strict";

const TEXTOS = {
  es: {
    app: "Encendido",
    // fijos del HTML
    anadir: "Añadir ordenador", llave: "Llave del móvil",
    // tarjetas
    encender: "Encender", apagar: "Apagar", editar: "Cambiar",
    est_encendido: "Encendido", est_apagado: "Apagado", est_desconocido: "Comprobando…", est_sin_ip: "Sin IP: no se puede comprobar",
    est_encendiendo: "Encendiendo…", est_apagando: "Apagándose…",
    vacio: "Aún no hay ningún ordenador. Añade uno para encenderlo desde aquí.",
    // formulario
    nuevo: "Nuevo ordenador", cambiar: "Cambiar ordenador",
    f_nombre: "Nombre", f_nombre_ph: "Torre, portátil…",
    f_mac: "Dirección MAC", f_mac_ayuda: "La de su tarjeta de red de cable. En Linux: ip link",
    f_host: "IP o nombre del ordenador", f_host_ayuda: "Para ver si está encendido y para apagarlo",
    f_usuario: "Usuario del ordenador", f_usuario_ayuda: "Para apagarlo por SSH. Déjalo vacío si solo quieres encenderlo",
    mas: "Más opciones",
    f_difusion: "Dirección de difusión", f_difusion_ayuda: "La de tu red, p. ej. 192.168.1.255. La señal también va siempre a 255.255.255.255",
    f_pwol: "Puerto de encendido", f_pver: "Puerto para ver si está encendido", f_pssh: "Puerto SSH",
    f_orden: "Orden de apagado", f_orden_ayuda: "Si en el ordenador pusiste la orden de la llave, este usa siempre la suya",
    guardar: "Guardar", cancelar: "Cancelar", borrar: "Borrar", cerrar: "Cerrar",
    falta_nombre: "Ponle un nombre.", mac_mal: "La dirección MAC tiene que tener 12 cifras, como 74:56:3C:4D:A1:C1.", error: "Ha habido un error.",
    borrar_q: n => `¿Borrar «${n}» de la lista?`,
    // apagar
    apagar_q: n => `¿Apagar «${n}»?`,
    apagar_q_txt: "Se cerrarán los programas que tenga abiertos, como al apagarlo desde su menú.",
    r_ok: n => `«${n}» se está apagando.`,
    r_no_responde: n => `«${n}» no contesta. ¿Está encendido y en la misma red?`,
    r_llave_no: n => `«${n}» no acepta la llave del móvil. Ponla en él desde el botón de la llave.`,
    r_llave_cambiada: n => `La llave de «${n}» ha cambiado desde la última vez. Si lo has reinstalado, acepta la nueva; si no, mejor no seguir.`,
    aceptar_nueva: "Aceptar la nueva",
    r_sin_permiso: n => `«${n}» ha aceptado la conexión, pero no deja apagar sin contraseña. Pega en él la orden de la llave: pone ese permiso.`,
    r_sin_usuario: n => `Falta el usuario de «${n}» para poder apagarlo.`,
    r_error: (n, d) => `No se ha podido apagar «${n}»${d ? ": " + d : "."}`,
    ver_llave: "Ver la llave",
    // encender
    enviado: n => `Señal de encendido enviada a «${n}».`,
    no_enviado: "No se ha podido mandar la señal. Revisa la dirección MAC.",
    // llave
    llave_txt1: "Para poder apagar un ordenador, este tiene que aceptar la llave del móvil. Se hace una sola vez en cada uno.",
    llave_txt2: "En el ordenador (Linux), abre una terminal, pega esta orden y escribe tu contraseña. Deja que el móvil solo pueda apagarlo, nada más:",
    llave_txt3: "Hace falta que el ordenador tenga el servidor SSH en marcha (en muchos Linux: sudo systemctl enable --now sshd).",
    llave_sola: "Solo la llave (para ponerla a mano en ~/.ssh/authorized_keys):",
    copiar_orden: "Copiar orden", copiar_llave: "Copiar llave", compartir: "Compartir", copiado: "Copiado.",
    llave_nueva: "Crear llave nueva",
    llave_nueva_q: "La llave actual dejará de valer y tendrás que poner la nueva en todos los ordenadores. ¿Seguir?",
    crear: "Crear",
  },
  en: {
    app: "PC Power",
    anadir: "Add computer", llave: "Phone key",
    encender: "Turn on", apagar: "Shut down", editar: "Edit",
    est_encendido: "On", est_apagado: "Off", est_desconocido: "Checking…", est_sin_ip: "No IP: can't check",
    est_encendiendo: "Starting up…", est_apagando: "Shutting down…",
    vacio: "No computers yet. Add one to turn it on from here.",
    nuevo: "New computer", cambiar: "Edit computer",
    f_nombre: "Name", f_nombre_ph: "Desktop, laptop…",
    f_mac: "MAC address", f_mac_ayuda: "Its wired network card's. On Linux: ip link",
    f_host: "Computer's IP or hostname", f_host_ayuda: "To see whether it's on and to shut it down",
    f_usuario: "User on the computer", f_usuario_ayuda: "To shut it down over SSH. Leave it blank if you only want to turn it on",
    mas: "More options",
    f_difusion: "Broadcast address", f_difusion_ayuda: "Your network's, e.g. 192.168.1.255. The signal is always sent to 255.255.255.255 too",
    f_pwol: "Wake-up port", f_pver: "Port used to check if it's on", f_pssh: "SSH port",
    f_orden: "Shutdown command", f_orden_ayuda: "If you set up the key's command on the computer, it always runs that one instead",
    guardar: "Save", cancelar: "Cancel", borrar: "Delete", cerrar: "Close",
    falta_nombre: "Give it a name.", mac_mal: "The MAC address needs 12 digits, like 74:56:3C:4D:A1:C1.", error: "Something went wrong.",
    borrar_q: n => `Remove “${n}” from the list?`,
    apagar_q: n => `Shut down “${n}”?`,
    apagar_q_txt: "Any open programs will be closed, just like shutting it down from its own menu.",
    r_ok: n => `“${n}” is shutting down.`,
    r_no_responde: n => `“${n}” isn't answering. Is it on and on the same network?`,
    r_llave_no: n => `“${n}” doesn't accept this phone's key. Add it on the computer using the key button.`,
    r_llave_cambiada: n => `“${n}” has a different key from last time. If you've reinstalled it, accept the new one; otherwise, better stop here.`,
    aceptar_nueva: "Accept new key",
    r_sin_permiso: n => `“${n}” let the phone in, but won't shut down without a password. Paste the key's command on it: that sets up the permission.`,
    r_sin_usuario: n => `“${n}” needs a user before it can be shut down.`,
    r_error: (n, d) => `Couldn't shut down “${n}”${d ? ": " + d : "."}`,
    ver_llave: "Show key",
    enviado: n => `Wake-up signal sent to “${n}”.`,
    no_enviado: "Couldn't send the signal. Check the MAC address.",
    llave_txt1: "To shut down a computer, it has to accept this phone's key. You only need to do it once per computer.",
    llave_txt2: "On the computer (Linux), open a terminal, paste this command and type your password. It lets the phone shut it down and nothing else:",
    llave_txt3: "The computer needs its SSH server running (on most Linux systems: sudo systemctl enable --now sshd).",
    llave_sola: "Just the key (to add it yourself to ~/.ssh/authorized_keys):",
    copiar_orden: "Copy command", copiar_llave: "Copy key", compartir: "Share", copiado: "Copied.",
    llave_nueva: "Create new key",
    llave_nueva_q: "The current key will stop working and you'll have to add the new one to every computer. Carry on?",
    crear: "Create",
  },
};

/** Idioma de la página: "es" o "en". */
const IDIOMA = (() => {
  const SIMILARES = ["es", "ca", "gl", "eu"];
  const lista = (navigator.languages && navigator.languages.length ? navigator.languages : [navigator.language || "en"]);
  for (const l of lista) {
    const base = String(l || "").toLowerCase().split(/[-_]/)[0];
    if (SIMILARES.includes(base)) return "es";
    if (base === "en") return "en";
  }
  return "en";
})();
document.documentElement.lang = IDIOMA === "es" ? "es" : "en-GB";

/** Texto de la clave en el idioma elegido (si falta, el castellano; si no, la propia clave). */
function tr(clave, ...args) {
  let v = TEXTOS[IDIOMA][clave];
  if (v === undefined) v = TEXTOS.es[clave];
  if (v === undefined) return clave;
  if (typeof v === "function") return v(...args);
  return v.replace(/\{(\d+)\}/g, (_, i) => args[i] === undefined ? "" : args[i]);
}

/** Rellena los textos fijos del HTML: data-t (contenido), data-t-placeholder, data-t-title, data-t-aria, data-t-alt. */
function traducirPagina() {
  for (const e of document.querySelectorAll("[data-t]")) e.textContent = tr(e.dataset.t);
  for (const e of document.querySelectorAll("[data-t-placeholder]")) e.placeholder = tr(e.dataset.tPlaceholder);
  for (const e of document.querySelectorAll("[data-t-title]")) e.title = tr(e.dataset.tTitle);
  for (const e of document.querySelectorAll("[data-t-aria]")) e.setAttribute("aria-label", tr(e.dataset.tAria));
  for (const e of document.querySelectorAll("[data-t-alt]")) e.alt = tr(e.dataset.tAlt);
}
