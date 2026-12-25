#!/usr/bin/env bash
# Instala o actualiza los botones de wifi-casa en Termux.
#   bash ~/wifi-casa/instalar.sh              instala o actualiza
#   bash ~/wifi-casa/instalar.sh configurar   cambia la contraseña o la tele
set -e
AQUI="$(cd "$(dirname "$0")" && pwd)"
BOTONES="$HOME/.shortcuts"

if ! python -c "import requests" 2>/dev/null; then
  command -v python >/dev/null || pkg install -y python
  pip install requests
fi

python "$AQUI/wifi_casa.py" "${1:-preparar}"

mkdir -p "$BOTONES"
chmod 700 "$BOTONES"
crear_boton() {
  printf '#!%s/bin/bash\n%s || read -r -p "Pulsa Intro para cerrar"\n' "$PREFIX" "$2" > "$BOTONES/$1"
  chmod 700 "$BOTONES/$1"
}
crear_boton "Cortar tele" "python '$AQUI/wifi_casa.py' cortar"
crear_boton "Devolver tele" "python '$AQUI/wifi_casa.py' devolver"
crear_boton "Actualizar" "{ git -C '$AQUI' pull --ff-only && bash '$AQUI/instalar.sh' && sleep 2; }"

# La primera versión guardaba aquí la contraseña. Ya no se usa.
rm -rf "$HOME/.boton-tele"

echo
echo "Listo, versión $(git -C "$AQUI" log -1 --format='%h del %cd' --date=format:'%d/%m/%Y %H:%M')."
