#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
for repo in SharedModules MediaServiceCore; do
 if [ ! -f "$repo/core_settings.gradle" ]; then
  git clone --recurse-submodules https://github.com/yuliskov/$repo.git "$repo"
 fi
done
chmod +x gradlew
./gradlew :wristvideo:assembleDebug
