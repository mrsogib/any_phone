// Root build file. Only declares which plugin versions the app module uses.
// [OWNER] zero third-party libraries: there is deliberately no dependency block anywhere in this project.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}
