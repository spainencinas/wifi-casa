# wifi-casa

Botones para el móvil (Android) que cortan y devuelven el wifi de la tele. Bloquean su dirección MAC en un punto de acceso Netgear WAX610, sin afectar a los demás aparatos.

## Instalar en un móvil

1. Instala **Termux** y **Termux:Widget** desde F-Droid (no desde Google Play):
   - https://f-droid.org/es/packages/com.termux/
   - https://f-droid.org/es/packages/com.termux.widget/
2. Conecta el móvil al wifi de casa y enciende la tele.
3. Abre Termux y pega esta línea:

   ```
   pkg update -y && pkg upgrade -y -o Dpkg::Options::=--force-confold && pkg install -y git python && git clone https://github.com/spainencinas/wifi-casa ~/wifi-casa && bash ~/wifi-casa/instalar.sh
   ```

4. Pon la contraseña de administrador del Netgear y elige la tele en la lista.
5. Añade el widget de Termux:Widget a la pantalla de inicio.

## Botones

- **Cortar tele**: la deja sin wifi. Un vídeo ya cargado puede seguir unos minutos.
- **Devolver tele**: le devuelve el wifi.
- **Actualizar**: descarga la última versión de este repositorio.

Solo funcionan con el móvil en el wifi de casa.

## Cambiar la contraseña o la tele

```
bash ~/wifi-casa/instalar.sh configurar
```

## Preparar el Netgear (una sola vez)

En su web, dentro de **Management**:

1. **Security > MAC ACL**: elige un grupo libre con política **Deny** y añade la MAC inventada `02-00-00-00-00-01`, para que no quede vacío.
2. **Wireless > Basic**: en cada red, abre **Advanced**, marca **MAC ACL** y elige ese grupo. No elijas uno de tipo *allow*: dejaría fuera a los demás aparatos.

## Si la tele sigue con internet

Mira si el router de la compañía emite otro wifi con el mismo nombre (luz WLAN encendida) y apágalo.

## Privacidad

La contraseña, la MAC y las direcciones se guardan solo en cada móvil, en `~/.config/wifi-casa/config.json`. No las subas aquí: el repositorio es público.

La forma de hablar con el Netgear parte del proyecto [rroller/netgear](https://github.com/rroller/netgear) (licencia MIT).
