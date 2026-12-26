#!/bin/sh
# Builds My Clones with Ubuntu's Android tools: apt install aapt apksigner zipalign libandroid-23-java android-framework-res openjdk-17-jdk-headless zip
# D8 comes from Google's bundletool jar; set BUNDLETOOL to its path.
set -e
cd "$(dirname "$0")"
BUNDLETOOL=${BUNDLETOOL:-bundletool.jar}
# The signing key lives outside this repository. An update only installs over the old app when the key is the same.
: "${KEYSTORE:?Set KEYSTORE to the path of the signing key (.jks)}"
: "${KEYSTORE_PASSWORD:?Set KEYSTORE_PASSWORD to its password}"
export KEYSTORE_PASSWORD
SDK=/usr/lib/android-sdk/platforms/android-23/android.jar
# javac 21 writes a class attribute this D8 cannot read, so JDK 17 compiles the code.
JAVAC=${JAVAC:-/usr/lib/jvm/java-17-openjdk-amd64/bin/javac}
rm -rf build && mkdir -p build/classes build/dex build/link/classes build/assets
# The link helper's code travels inside the app as a file.
"$JAVAC" -Xlint:-options -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $SDK -d build/link/classes $(find link -name '*.java')
java -cp "$BUNDLETOOL" com.android.tools.r8.D8 --release --min-api 29 --lib $SDK --output build/link $(find build/link/classes -name '*.class')
mv build/link/classes.dex build/assets/link.dex
aapt2 compile --dir res -o build/res.zip
aapt2 link -I /usr/share/android-framework-res/framework-res.apk --manifest AndroidManifest.xml --java build/gen -A build/assets -o build/base.apk build/res.zip
"$JAVAC" -Xlint:-options -Xlint:-deprecation -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $SDK -d build/classes $(find src build/gen -name '*.java')
java -cp "$BUNDLETOOL" com.android.tools.r8.D8 --release --min-api 29 --lib $SDK --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../base.apk classes.dex)
zipalign -f -p 4 build/base.apk build/aligned.apk
apksigner sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASSWORD --ks-key-alias myclones --out MyClones.apk build/aligned.apk
rm -f MyClones.apk.idsig
echo "Built MyClones.apk"
