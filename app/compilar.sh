#!/usr/bin/env bash
# Compila wifi-casa.apk sin Gradle. En Ubuntu:
#   apt install default-jdk aapt apksigner zipalign dalvik-exchange
# Necesita: ANDROID_JAR (android.jar de la API 34 o 35), JAR_RECURSOS (el de la API 33, si aapt2 es antiguo), LLAVE (almacén de firma) y CLAVE_LLAVE.
# Para publicar una versión nueva, sube VERSION: el móvil compara ese número con version.txt.
set -e
VERSION="${VERSION:?Falta VERSION, por ejemplo VERSION=2}"
cd "$(dirname "$0")"
SALIDA=../wifi-casa.apk
S="$(mktemp -d)"; trap 'rm -rf "$S"' EXIT
aapt2 compile --dir res -o "$S/res.zip"
aapt2 link -I "${JAR_RECURSOS:-$ANDROID_JAR}" --manifest AndroidManifest.xml --java "$S/gen" -o "$S/base.apk" \
  --min-sdk-version 26 --target-sdk-version 35 --version-code "$VERSION" --version-name "$VERSION" "$S/res.zip"
mkdir "$S/clases"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$ANDROID_JAR" -d "$S/clases" \
  $(find src "$S/gen" -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output="$S/classes.dex" "$S/clases"
(cd "$S" && zip -q base.apk classes.dex)
zipalign -f 4 "$S/base.apk" "$S/lista.apk"
apksigner sign --ks "$LLAVE" --ks-pass env:CLAVE_LLAVE --out "$SALIDA" "$S/lista.apk"
apksigner verify --print-certs "$SALIDA" | grep -v WARNING
echo "$VERSION" > ../version.txt
