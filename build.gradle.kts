buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Official AGP 9 built-in Kotlin KGP override (fixes GHSA-r937-wjx7-w2jp).
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
        constraints {
            classpath("com.google.guava:guava:33.7.2-jre") {
                because("Fix GHSA-xxph-c9ww-hj94 in AGP buildscript classpath")
            }
            classpath("org.apache.commons:commons-lang3:3.18.0") {
                because("Fix GHSA-j288-q9x7-2f5v in AGP buildscript classpath")
            }
            classpath("org.bitbucket.b_c:jose4j:0.9.6") {
                because("Fix GHSA-3677-xxcr-wjqv in AGP bundletool buildscript classpath")
            }
            classpath("org.bouncycastle:bcpkix-jdk18on:1.85") {
                because("Fix GHSA-wg6q-6289-32hp in AGP signing classpath")
            }
            classpath("org.bouncycastle:bcprov-jdk18on:1.85") {
                because("Fix GHSA-9pwp-9qqc-pr26 and GHSA-qp49-qgx5-5m26 in AGP signing classpath")
            }
            classpath("org.bouncycastle:bcutil-jdk18on:1.85") {
                because("Keep Bouncy Castle modules aligned on 1.85")
            }
            classpath("org.jdom:jdom2:2.0.6.1") {
                because("Fix GHSA-2363-cqg2-863c in AGP jetifier buildscript classpath")
            }
        }
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
}
