// =============================================================================
//  :core-pcsx — PCSX-ReARMed libretro core (GPLv2-or-later), native only.
//  Produces libpcsx_rearmed_libretro.so; contains no Kotlin/Java code.
//  Source: third_party/pcsx_rearmed (commit in third_party/PCSX_REARMED_COMMIT.txt)
// =============================================================================
plugins {
    id("com.android.library")
}

android {
    namespace = "com.quillandcell.ps1.corepcsx"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        ndk {
            // arm64 = real phones; x86_64 = the Android Studio emulator
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=none")  // pure C, no C++ runtime needed
            }
        }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}
