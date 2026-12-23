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
        versionName = "0.2.5-alpha01"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
EOF

cat > app/src/main/AndroidManifest.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />

    <queries>
        <intent>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent>
        <intent>
            <action android:name="android.intent.action.VIEW" />
            <data android:scheme="content" android:mimeType="*/*" />
        </intent>
    </queries>

    <application
        android:allowBackup="false"
        android:label="GameRack"
        android:icon="@drawable/ic_gamerack"
        android:roundIcon="@drawable/ic_gamerack"
        android:supportsRtl="true"
        android:theme="@style/GameRackTheme">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:screenOrientation="portrait"
            android:windowSoftInputMode="adjustResize">

            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>

        </activity>

    </application>

</manifest>
EOF

cat > app/src/main/res/values/styles.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<resources>

    <style name="GameRackTheme"
        parent="android:style/Theme.Material.NoActionBar">

        <item name="android:fontFamily">sans</item>
        <item name="android:colorAccent">#9ACB9E</item>
        <item name="android:windowBackground">#121613</item>
        <item name="android:colorBackground">#121613</item>
        <item name="android:statusBarColor">#121613</item>
        <item name="android:navigationBarColor">#1B211D</item>
        <item name="android:textColorPrimary">#F0F3EF</item>
        <item name="android:textColorSecondary">#959F97</item>
        <item name="android:windowLightStatusBar">false</item>
        <item name="android:windowLightNavigationBar">false</item>

    </style>

</resources>
EOF

cat > app/src/main/res/drawable/ic_gamerack.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

    <path
        android:fillColor="#121613"
        android:pathData="M0,0H108V108H0Z" />

    <path
        android:fillColor="#00000000"
        android:strokeColor="#9ACB9E"
        android:strokeWidth="7"
        android:strokeLineCap="round"
        android:strokeLineJoin="round"
        android:pathData="M75,33 C68,25 58,23 48,25 C35,27 27,37 24,52 L20,70 C18,82 29,86 36,78 L45,68 L63,68 L72,78 C79,86 90,82 88,70 L84,53 L59,53" />

    <path
        android:fillColor="#00000000"
        android:strokeColor="#9ACB9E"
        android:strokeWidth="4.5"
        android:strokeLineCap="round"
        android:pathData="M34,48H48 M41,41V55" />

    <path
        android:fillColor="#9ACB9E"
        android:pathData="M64,38a3,3 0,1 0,6 0a3,3 0,1 0,-6 0" />

    <path
        android:fillColor="#9ACB9E"
        android:pathData="M74,43a3,3 0,1 0,6 0a3,3 0,1 0,-6 0" />

</vector>
EOF
