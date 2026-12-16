// Top-level build file where you can add configuration options common to all sub-projects/modules.
// R8 is pinned ahead of the one bundled with AGP 9.5.3 (9.5.29). That version's register allocator
// broke the release build twice on the wall's task screen, a method with more than 255 registers:
// once on 14 December 2026 (docs/review/verify-error.md) and again on 15 December, when it wrote
// three values into one register and Android refused the class at launch. Remove this pin once AGP
// bundles 9.5.39 or later.
buildscript {
    repositories {
        google()
    }
    dependencies {
        classpath("com.android.tools:r8:9.5.39")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}