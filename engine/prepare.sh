#!/bin/bash
# Unpacks the LibreOffice engine (MPL 2.0, F-Droid build 26.2.7.3) for the Vault app.
# dl/lo_135.apk = normal phones (arm64-v8a), lo_134 = old 32-bit phones (armeabi-v7a), lo_133 = emulator (x86_64).
#   https://f-droid.org/repo/org.documentfoundation.libreoffice_135.apk
set -e; cd "$(dirname "$0")"
get() { unzip -oq "dl/$1" "lib/$2/*" 'assets/program/*' 'assets/share/*' 'assets/unpack/*' -d "x-$2"
  mkdir -p "jni-$2/$2"; cp "x-$2/lib/$2/"*.so "jni-$2/$2/"; }
get lo_135.apk arm64-v8a
rm -rf assets; cp -r x-arm64-v8a/assets assets
for p in "lo_134.apk armeabi-v7a" "lo_133.apk x86_64"; do set -- $p
  if [ -f dl/$1 ]; then get $1 $2; diff -rq x-$2/assets x-arm64-v8a/assets || true; fi; done
rm -rf x-*; du -sh assets jni-*
