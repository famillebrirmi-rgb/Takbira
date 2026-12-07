#!/bin/bash
# Fabrique l'IPA non signée de Takbira sur ton Mac (Xcode requis).
# Depuis le dossier du projet :   bash ios/construire.sh
# Résultat : ios/build/Takbira-iPhone-vX.XX.XX.XX.ipa (à installer avec Sideloadly, AltStore ou SideStore)
set -euo pipefail
cd "$(dirname "$0")/.."

command -v xcodebuild >/dev/null || { echo "❌ Installe Xcode (App Store), puis : sudo xcode-select -s /Applications/Xcode.app"; exit 1; }
command -v node >/dev/null || { echo "❌ Installe Node.js (nodejs.org, ou : brew install node)"; exit 1; }

V=$(grep -o "const VERSION = '[^']*'" source/iqra.html | sed "s/.*'\(.*\)'/\1/")
read MA MI PA PB <<< "$(echo "$V" | sed -E 's/^V([0-9]+) ([0-9]+)\.([0-9]+)\.([0-9]+)$/\1 \2 \3 \4/')"
TAG="v$(echo "$V" | tr -d 'V' | tr ' ' '.' | sed 's/^\.//')"
echo "▶ Takbira $V"

# 1. La page, protégée comme dans l'APK (obfuscation si javascript-obfuscator est installé)
[ -d node_modules/esbuild ] || npm install --no-save esbuild@0.24.0 javascript-obfuscator@4.1.1
IQRA_LOCK=ios IQRA_OBF=1 IQRA_BUILD_ID="mac-$(date +%Y%m%d-%H%M)" node tools/build_android.mjs source/iqra.html ios/Iqra/www/index.html
python3 tools/bundle_fonts.py ios/Iqra/www/index.html || echo "(polices non intégrées : l'appli les chargera en ligne)"

# 2. Compilation sans signature
rm -rf ios/build/Build/Products
xcodebuild -project ios/Iqra.xcodeproj -scheme Iqra -configuration Release \
  -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath ios/build \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" \
  MARKETING_VERSION="$MA.$((10#$MI)).$((10#$PA))" CURRENT_PROJECT_VERSION="$MA$MI$PA$PB" \
  build > ios/build.log 2>&1 || true
APP=ios/build/Build/Products/Release-iphoneos/Takbira.app
if [ ! -f "$APP/www/index.html" ]; then
  grep -E "error:" ios/build.log | head -20; echo "❌ Compilation échouée : détails dans ios/build.log"; exit 1
fi

# 3. Emballage .ipa
rm -rf ios/build/ipa && mkdir -p ios/build/ipa/Payload && cp -R "$APP" ios/build/ipa/Payload/
(cd ios/build/ipa && zip -qry "../Takbira-iPhone-$TAG.ipa" Payload)
echo "✅ IPA prête : ios/build/Takbira-iPhone-$TAG.ipa"
