# wifi-casa

App de Android que corta y devuelve el wifi de la tele. Bloquea su dirección MAC en un punto de acceso Netgear WAX610, sin afectar a los demás aparatos.

**Descargar:** https://github.com/spainencinas/wifi-casa/raw/main/wifi-casa.apk

## Instalar en un móvil

1. Conecta el móvil al wifi de casa y enciende la tele.
2. Abre el enlace de arriba en el móvil, descarga el archivo y ábrelo. Android pedirá permiso para instalar apps desde el navegador.
3. Abre **Wifi casa** y pulsa **Empezar**. La app busca sola el Netgear.
4. Pon la contraseña de administrador del Netgear y elige la tele en la lista.
5. Pulsa **Añadir botones al móvil** para tener «Cortar tele» y «Devolver tele» en la pantalla de inicio o en el panel rápido.

La app se abre con la huella (o con el PIN del móvil, si no hay huella). Los botones rápidos cambian la tele sin abrir la app ni pedir la huella, y avisan al terminar.

Un vídeo ya cargado puede seguir unos minutos después de cortar. Solo funciona con el móvil en el wifi de casa. Cuando hay una versión nueva, la app avisa.

## Preparar el Netgear (una sola vez)

En su web, dentro de **Management**:

1. **Security > MAC ACL**: elige un grupo libre con política **Deny** y añade la MAC inventada `02-00-00-00-00-01`, para que no quede vacío.
2. **Wireless > Basic**: en cada red, abre **Advanced**, marca **MAC ACL** y elige ese grupo. No elijas uno de tipo *allow*: dejaría fuera a los demás aparatos.

## Si la tele sigue con internet

Mira si el router de la compañía emite otro wifi con el mismo nombre (luz WLAN encendida) y apágalo.

## Privacidad

La contraseña, la MAC y las direcciones se guardan solo en cada móvil. No las subas aquí: el repositorio es público.

## Código

- `app/`: la app. Se compila con `app/compilar.sh`, que deja `wifi-casa.apk` y `version.txt` en la raíz. La llave de firma no está en el repositorio; sin ella, los móviles no aceptan la actualización.
- `instalar.sh` y `wifi_casa.py`: versión anterior, con botones de Termux. Se instala con `git clone https://github.com/spainencinas/wifi-casa ~/wifi-casa && bash ~/wifi-casa/instalar.sh`.

La forma de hablar con el Netgear parte del proyecto [rroller/netgear](https://github.com/rroller/netgear) (licencia MIT).
