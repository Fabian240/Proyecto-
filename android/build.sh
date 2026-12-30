#!/bin/bash
# Compila la app: build.sh CARPETA_SDK CLAVE.jks SALIDA.apk
# Necesita un SDK con platforms/android-34 y build-tools/35.0.0, un JDK 17+ y la
# contraseña de la clave en KEYSTORE_PASSWORD. SPOTIFY_ID es opcional: si falta, se pega en la app.
set -euo pipefail
[ $# = 3 ] || { sed -n 2,4p "$0"; exit 1; }
: "${KEYSTORE_PASSWORD:?falta KEYSTORE_PASSWORD}"
SDK="$(readlink -f "$1")"; KEY="$(readlink -f "$2")"; OUT="$(readlink -f "$3")"
cd "$(dirname "$(readlink -f "$0")")"
TOOLS="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-34/android.jar"
JSCH_VERSION=2.28.0
JSCH_SHA256=916f950708937fa1e7813f1e0b6879854e456c10770033dee54fa4df1de73974

rm -rf build
mkdir -p build/{assets,classes,dex,gen}
for repo in https://repo1.maven.org https://maven-central.storage-download.googleapis.com; do
    curl -fsSL -o build/jsch.jar \
        "$repo/maven2/com/github/mwiede/jsch/$JSCH_VERSION/jsch-$JSCH_VERSION.jar" && break
done
echo "$JSCH_SHA256  build/jsch.jar" | sha256sum -c --quiet

cp -r assets/* build/assets/
./bundle.sh build/assets
printf %s "${SPOTIFY_ID:-}" > build/assets/spotify.txt

"$TOOLS/aapt2" compile --dir res -o build/res.zip
"$TOOLS/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -A build/assets \
    -0 gz --java build/gen --proguard build/keep.pro -o build/app.apk build/res.zip
javac --release 11 -encoding UTF-8 -Xlint:-options -cp "$JAR:build/jsch.jar" \
    -d build/classes java/com/chomelo/panel/*.java build/gen/com/chomelo/panel/R.java
jar cf build/classes.jar -C build/classes .
# R8 quita lo que sobra y cambia los nombres internos, para que cueste más copiar la app.
java -cp "$TOOLS/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 26 --lib "$JAR" \
    --pg-conf build/keep.pro --pg-conf keep.pro --pg-map-output build/mapping.txt \
    --output build/dex build/classes.jar build/jsch.jar
(cd build/dex && zip -q ../app.apk classes*.dex)
"$TOOLS/zipalign" -f -p 4 build/app.apk build/aligned.apk
"$TOOLS/apksigner" sign --ks "$KEY" --ks-pass env:KEYSTORE_PASSWORD --out "$OUT" build/aligned.apk
"$TOOLS/apksigner" verify "$OUT"
echo "✅ $OUT"
