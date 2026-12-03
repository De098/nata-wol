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
- **Apagar, reiniciar o suspender:** se conecta por SSH con una llave ECDSA creada en el móvil. La llave del ordenador se apunta la primera vez y, si cambia, no se manda nada sin preguntar.
- **Desde fuera de casa (Tailscale u otra VPN):** el estado y el apagado prueban también la IP de Tailscale del ordenador. Para encender, la app pide por SSH a un **puente** (un aparato siempre encendido en casa, por ejemplo un móvil viejo con Termux) que lance la señal en la red de casa.
- **Encender a una hora:** cada ordenador puede encenderse solo a una hora fija: ciertos días de la semana, por turnos («2 días sí, 1 no») o ciertos días del mes (si el mes no tiene ese día, el último). Lo hace el móvil con una alarma de Android, así que a esa hora tiene que estar encendido y en la misma red que el ordenador (o con el puente).
- **Botón en los ajustes rápidos:** un botón «Encender» en la persiana de arriba de Android para el ordenador que elijas.
- **Moonlight y acceso directo:** cada ordenador puede abrir Moonlight al encenderlo (si está instalada) y tener un acceso directo en la pantalla de inicio que lo enciende con un toque.
- **Grupos:** agrupa ordenadores para encenderlos todos a la vez o apagarlos todos (nunca reiniciar ni suspender en grupo; antes de apagar pide confirmación y enseña la lista).
- **Estado por SSH:** en la tarjeta del ordenador encendido salen el tiempo encendido, la temperatura (solo Linux) y el uso de CPU, pidiéndolo como mucho una vez por minuto. Solo si el ordenador tiene la orden de la 0.5: con una orden anterior, pedir el estado lo apagaría; por eso va detrás de un interruptor.
- **Probar:** cada parte del formulario tiene un botón «Probar» que comprueba la conexión y la llave **sin apagar nada**.

## Preparar el ordenador

El formulario de cada ordenador está en cuatro tarjetas: **1 Encender** (nombre y MAC), **2 Ver y apagar** (IP, usuario), **3 Desde fuera** (IP de Tailscale y puente) y **4 Encender a una hora**. Las instrucciones y las órdenes salen en pestañas **Windows / Linux**.

Para encender, en el ordenador hay que activar Wake on LAN en la BIOS y, en Windows, además «Reactivar el equipo» y «Wake on Magic Packet» en la tarjeta de red y quitar el «Inicio rápido». Tiene que ir por cable.

Para apagar, «Preparar este ordenador» da una orden para pegar una vez:

- **Windows 10/11** (Terminal como administrador): instala y arranca el servidor OpenSSH de Windows, abre el puerto 22 en el cortafuegos si hace falta, guarda `C:\ProgramData\ssh\nata-wol.cmd` y añade la llave del móvil a `administrators_authorized_keys` con `restrict,command="C:\ProgramData\ssh\nata-wol.cmd"`.
- **Linux:** guarda `~/.ssh/nata-wol.sh`, añade la llave a `~/.ssh/authorized_keys` con `restrict,command="sh .ssh/nata-wol.sh"` y crea `/etc/sudoers.d/encendido` para apagar, reiniciar y suspender sin contraseña. Necesita el servidor SSH en marcha (`sudo systemctl enable --now sshd`).

En los dos casos, esa llave **solo** puede apagar, reiniciar o suspender el ordenador: el guion reinicia si el móvil manda `reiniciar`, suspende con `suspender` y apaga con cualquier otra cosa. Los ordenadores preparados con la orden de antes (hasta la 0.3) solo se pueden apagar: para reiniciar y suspender hay que pegar la orden nueva y activar «Reiniciar y suspender» en la tarjeta 2.

Desde la 0.5 el guion también entiende `estado`, que solo lee (tiempo encendido, CPU y temperatura) y sale sin apagar. Los ordenadores preparados con una orden anterior hay que prepararlos de nuevo antes de activar «Ver tiempo encendido, temperatura y CPU».

El puente se prepara igual, con su orden: instala `~/despertar.py` y deja que la llave del móvil solo pueda lanzar la señal de encendido.

## Cómo está hecha

- Interfaz: una página web empaquetada (`app/src/main/assets/web`) en un WebView, sin acceso a internet.
- Kotlin: red (Wake-on-LAN, comprobación, SSH), widget, botón de los ajustes rápidos y alarmas del encendido programado.
- Única dependencia: [JSch](https://github.com/mwiede/jsch) (licencia BSD), cliente SSH en Java.
- Permisos: `INTERNET` (para hablar con tus ordenadores), `SCHEDULE_EXACT_ALARM` (encender a la hora en punto; si no se da, puede retrasarse unos minutos) y `RECEIVE_BOOT_COMPLETED` (volver a poner las alarmas al encender el móvil).

## Compilar

`./gradlew assembleRelease`

## Licencias

- Código: GPL-3.0 (ver `LICENSE`).
- Fuente Nunito: SIL Open Font License 1.1 (`app/src/main/assets/web/nunito-LICENCIA.txt`).
- JSch: BSD.
