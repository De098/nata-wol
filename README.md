# Wake on LAN (WoL)

App libre para Android que **enciende** ordenadores por la red (Wake-on-LAN) y los **apaga** de forma ordenada por SSH. Hermana de Recordatorios, Cartera y Gasolineras: mismo estilo, tema claro, sin cuentas ni servidores.

## Cómo funciona

- **Encender:** manda el paquete mágico de Wake-on-LAN tres veces, a la dirección de difusión de la red y a 255.255.255.255, a los puertos 9 (o el elegido) y 7. En la BIOS del ordenador tiene que estar permitido el encendido por red (normalmente: ErP desactivado y Wake on LAN activado).
- **Saber si está encendido:** intenta una conexión TCP corta a un puerto (22 por defecto) cada pocos segundos mientras la app está a la vista.
- **Apagar:** se conecta por SSH con una llave ECDSA creada en el móvil y ejecuta `sudo -n systemctl poweroff`. La llave del ordenador se apunta la primera vez y, si cambia, no se manda nada sin preguntar.

## Preparar un ordenador (Linux) para el apagado

En la app, botón de la llave → «Copiar orden», y pegarla una vez en una terminal del ordenador. La orden:

1. añade la llave del móvil a `~/.ssh/authorized_keys` con `restrict,command="sudo -n systemctl poweroff"`, de modo que esa llave **solo** puede apagar;
2. crea `/etc/sudoers.d/encendido` para que el usuario pueda ejecutar `systemctl poweroff` sin contraseña.

El ordenador necesita el servidor SSH en marcha (`sudo systemctl enable --now sshd`).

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
