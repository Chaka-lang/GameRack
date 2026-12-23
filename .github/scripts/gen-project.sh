#!/usr/bin/env bash
set -e
mkdir -p app/src/main/java/com/gamerack/launcher app/src/main/res/values app/src/main/res/drawable
cp src/*.kt app/src/main/java/com/gamerack/launcher/

cat > settings.gradle.kts <<'EOF'
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "GameRack"
include(":app")
EOF

cat > build.gradle.kts <<'EOF'
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.21" apply false
}
EOF

cat > gradle.properties <<'EOF'
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
EOF

cat > app/build.gradle.kts <<'EOF'
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.gamerack.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gamerack.launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "debug"
    }
}
EOF

cat > app/src/main/AndroidManifest.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="debug" android:icon="@drawable/ic_gamerack">
        <activity android:name=".MainActivity" android:exported="true" />
    </application>
</manifest>
EOF

cat > app/src/main/res/values/styles.xml <<'EOF'
<resources><style name="AppTheme" parent="android:style/Theme.Material.NoActionBar" /></resources>
EOF

cat > app/src/main/res/drawable/ic_gamerack.xml <<'EOF'
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#121613" android:pathData="M0,0H24V24H0Z" />
</vector>
EOF
