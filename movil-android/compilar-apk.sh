#!/usr/bin/env bash
# Compila la app de Android (Kotlin, Gradle), corre antes sus pruebas JVM y deja el APK firmado en
# Salida/ingresos-gastos-movil-<versión>.apk. Lo usa ~/Repo/Scripts/publicar.sh en la PC; también se puede correr a mano.
# La clave de firma es la de siempre (~/.android): sin ella Android no instala la versión nueva encima.
set -euo pipefail
cd "$(dirname "$(realpath "$0")")"
NOMBRE=ingresos-gastos-movil
KS=~/.android/ingresos-gastos.keystore
ALIAS=ingresosgastos
CLAVE=~/.android/ingresos-gastos.clave
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk} JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}
export PATH=$JAVA_HOME/bin:$PATH
BT=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)

# Sin daemons que queden abiertos (ni el de Gradle ni el de Kotlin)
rm -rf app/build/outputs/apk/release
./gradlew --no-daemon -q -Pkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest :app:assembleRelease

IN=app/build/outputs/apk/release/app-release-unsigned.apk
VER=$("$BT/aapt2" dump badging "$IN" | grep -oP "versionName='\K[^']+")
mkdir -p ../Salida
OUT=../Salida/$NOMBRE-$VER.apk
TMP=$(mktemp --suffix=.apk)
"$BT/zipalign" -f -p 4 "$IN" "$TMP"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias "$ALIAS" --ks-pass file:"$CLAVE" --out "$OUT" "$TMP" 2>/dev/null
rm -f "$TMP" "$OUT.idsig"
"$BT/apksigner" verify "$OUT" 2>/dev/null
echo "Listo: Salida/$NOMBRE-$VER.apk ($(du -h "$OUT" | cut -f1))"
