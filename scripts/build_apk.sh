#!/usr/bin/env bash
set -e
export JAVA_HOME=/nix/store/xad649j61kwkh0id5wvyiab5rliprp4d-openjdk-17.0.15+6
export ANDROID_HOME=/home/runner/android-sdk
export ANDROID_SDK_ROOT=/home/runner/android-sdk
export PATH=$JAVA_HOME/bin:$PATH
export GRADLE_USER_HOME=/home/runner/.gradle
cd /home/runner/workspace/artifacts/kas-buhgalteriya/android
./gradlew assembleDebug --no-daemon
echo "BUILD_EXIT=$?"
cp app/build/outputs/apk/debug/app-debug.apk /home/runner/workspace/downloads/kas-buhgalteriya.apk
cp app/build/outputs/apk/debug/app-debug.apk /home/runner/workspace/artifacts/kas-buhgalteriya/public/kas-buhgalteriya.apk
echo "APK_COPIED"
