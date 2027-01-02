# Gecko Browser 0.2
Android (ARM64) browser built on GeckoView.

## Build
Push to the root of a GitHub repository, then open Actions > Build APK and download the artifact.

## Engine updates
Nothing is checked automatically. Press "Run workflow" to look for a newer GeckoView; an upload only builds. The new
version is committed only if the build succeeds. You still install the APK yourself.

## Install updates over the old app (do once)
    keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
      -alias androiddebugkey -keyalg RSA -validity 10000 -dname "CN=Gecko Browser"
    base64 -w0 debug.keystore
Save the output as the repository secret DEBUG_KEYSTORE. Keep the file private. The first APK signed
with it needs the old app uninstalled.
