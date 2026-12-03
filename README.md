# Nata WoL

App libre para Android que **enciende** ordenadores por la red (Wake-on-LAN) y los **apaga** de forma ordenada por SSH. Hermana de Recordatorios, Cartera y Gasolineras: mismo estilo, tema claro, sin cuentas ni servidores.

[![Descargar APK](https://img.shields.io/github/v/release/De098/nata-wol?label=Descargar%20APK&logo=android&style=for-the-badge)](https://github.com/De098/nata-wol/releases/latest)
[![Obtainium](https://img.shields.io/badge/Obtainium-actualizaciones%20autom%C3%A1ticas-5a4fcf?style=for-the-badge)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/De098/nata-wol)

Descarga el `.apk` de la última versión (en **Assets**) y ábrelo en el móvil. Con [Obtainium](https://github.com/ImranR98/Obtainium)
se instala y se actualiza sola: pulsa el segundo botón desde el móvil o añade `https://github.com/De098/nata-wol`.
Android 10 o superior. Licencia GPL-3.0.

## Cómo funciona

- **Encender:** manda el paquete mágico de Wake-on-LAN tres veces a toda la red de casa (a la dirección de difusión de la wifi a la que está conectado el móvil, que la app calcula sola, y a 255.255.255.255), a los puertos 9 (o el elegido) y 7. Se apunta por la **MAC**: con el ordenador apagado no hay IP a la que mandarlo.
- **Saber si está encendido:** intenta una conexión TCP corta al puerto SSH (22 por defecto) cada pocos segundos mientras la app está a la vista.
- **Apagar:** se conecta por SSH con una llave ECDSA creada en el móvil. La llave del ordenador se apunta la primera vez y, si cambia, no se manda nada sin preguntar.
- **Desde fuera de casa (Tailscale u otra VPN):** el estado y el apagado prueban también la IP de Tailscale del ordenador. Para encender, la app pide por SSH a un **puente** (un aparato siempre encendido en casa, por ejemplo un móvil viejo con Termux) que lance la señal en la red de casa.
- **Probar:** cada parte del formulario tiene un botón «Probar» que comprueba la conexión y la llave **sin apagar nada**.

## Preparar el ordenador

El formulario de cada ordenador está en tres tarjetas: **1 Encender** (nombre y MAC), **2 Ver y apagar** (IP, usuario) y **3 Desde fuera** (IP de Tailscale y puente). Las instrucciones y las órdenes salen en pestañas **Windows / Linux**.

Para encender, en el ordenador hay que activar Wake on LAN en la BIOS y, en Windows, además «Reactivar el equipo» y «Wake on Magic Packet» en la tarjeta de red y quitar el «Inicio rápido». Tiene que ir por cable.

Para apagar, «Preparar este ordenador» da una orden para pegar una vez:

- **Windows 10/11** (Terminal como administrador): instala y arranca el servidor OpenSSH de Windows, abre el puerto 22 en el cortafuegos si hace falta y añade la llave del móvil a `administrators_authorized_keys` con `restrict,command="shutdown /s /t 0"`.
- **Linux:** añade la llave a `~/.ssh/authorized_keys` con `restrict,command="sudo -n systemctl poweroff"` y crea `/etc/sudoers.d/encendido` para apagar sin contraseña. Necesita el servidor SSH en marcha (`sudo systemctl enable --now sshd`).

En los dos casos, esa llave **solo** puede apagar el ordenador.

El puente se prepara igual, con su orden: instala `~/despertar.py` y deja que la llave del móvil solo pueda lanzar la señal de encendido.

## Cómo está hecha

- Interfaz: una página web empaquetada (`app/src/main/assets/web`) en un WebView, sin acceso a internet.
- Kotlin: red (Wake-on-LAN, comprobación, SSH) y widget.
- Única dependencia: [JSch](https://github.com/mwiede/jsch) (licencia BSD), cliente SSH en Java.
- Permiso: solo `INTERNET` (para hablar con tus ordenadores).

## Compilar

`./gradlew assembleRelease`

## Licencias

- Código: GPL-3.0 (ver `LICENSE`).
- Fuente Nunito: SIL Open Font License 1.1 (`app/src/main/assets/web/nunito-LICENCIA.txt`).
- JSch: BSD.
