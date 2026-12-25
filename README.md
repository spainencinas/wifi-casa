# wifi-casa

App de Android para la familia que corta y devuelve el wifi de la tele, la consola o cualquier otro aparato. Bloquea su dirección MAC en un punto de acceso Netgear WAX610, sin afectar a los demás.

**Descargar:** https://github.com/spainencinas/wifi-casa/raw/main/wifi-casa.apk

## Instalar en un móvil

1. Conecta el móvil al wifi de casa.
2. Abre el enlace de arriba, descarga el archivo y ábrelo. Android pedirá permiso para instalar apps desde el navegador.
3. Abre **Wifi casa** y pulsa **Empezar**. La app busca sola el Netgear; solo hay que poner su contraseña de administrador.
4. Los aparatos que ya haya añadido otro móvil aparecen solos. Para añadir más, **Añadir aparato o grupo**.
5. **Poner botones en este móvil** crea accesos en la pantalla de inicio y en el panel rápido.

## Cómo funciona

- **Aparatos compartidos:** la lista se guarda en el propio Netgear, en un grupo de MAC ACL libre que la app llama «App wifi casa 2». No la borres ni la asignes a una red. («App wifi casa», a secas, es de las versiones 3 y 4: se puede vaciar cuando todos los móviles tengan la 5.)
- **Grupos:** por ejemplo, todas las consolas o todo lo de una persona. Se cortan y se devuelven de una vez.
- **Cortes con hora:** 30 minutos, 1 hora, 2 horas, hasta mañana, hasta la hora que se diga o sin límite.
- **Horarios:** se repiten los días elegidos. Si se devuelve el wifi a mitad, no se vuelve a cortar hasta el siguiente.
- **Quién cumple las horas:** el Netgear no sabe de horas, así que lo hace un móvil con la app conectado al wifi de casa. Si no hay ninguno, se hará cuando vuelva el primero (como mucho, media hora después).
- **Botones rápidos:** cambian el aparato sin abrir la app ni pedir la huella, y avisan al terminar.
- **Huella:** la app la pide al entrar. Tras 5 fallos hay que esperar un minuto. Sin huella registrada, pide el PIN del móvil.
- **Código de rescate:** si a un móvil se le bloquea la huella, puede entrar con el código que enseña el otro en **Ajustes**, que cambia cada 30 segundos. Funciona sin internet, siempre que los dos tengan guardada la misma contraseña del Netgear y la hora automática.
- Un vídeo ya cargado puede seguir unos minutos después de cortar.
- Solo funciona con el móvil en el wifi de casa. Cuando hay una versión nueva, la app avisa.

## Preparar el Netgear (una sola vez)

En su web, dentro de **Management**:

1. **Security > MAC ACL**: elige un grupo libre con política **Deny** y añade la MAC inventada `02-00-00-00-00-01`, para que no quede vacío.
2. **Wireless > Basic**: en cada red, abre **Advanced**, marca **MAC ACL** y elige ese grupo. No elijas uno de tipo *allow*: dejaría fuera a los demás aparatos.

## Si un aparato cortado sigue con internet

Mira si el router de la compañía emite otro wifi con el mismo nombre (luz WLAN encendida) y apágalo.

## Privacidad

La contraseña se guarda solo en cada móvil, y los aparatos, en el Netgear. No las subas aquí: el repositorio es público.

## Código

- `app/`: la app. Se compila con `app/compilar.sh`, que deja `wifi-casa.apk` y `version.txt` en la raíz. La llave de firma no está en el repositorio; sin ella, los móviles no aceptan la actualización.
- `instalar.sh` y `wifi_casa.py`: versión anterior, con botones de Termux. Se instala con `git clone https://github.com/spainencinas/wifi-casa ~/wifi-casa && bash ~/wifi-casa/instalar.sh`.

La forma de hablar con el Netgear parte del proyecto [rroller/netgear](https://github.com/rroller/netgear) (licencia MIT).
