pluginManagement {
    repositories {
        google()
        // AGP's classpath resolves here, separately from the app and test dependencies.
        providers.environmentVariable("LOKALIZED_MAVEN_CENTRAL_MIRROR").orNull?.let { maven(it) }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        providers.environmentVariable("LOKALIZED_MAVEN_CENTRAL_MIRROR").orNull?.let { maven(it) }
        mavenCentral()
    }
}
rootProject.name = "lokalized-android-example"
include(":app")
