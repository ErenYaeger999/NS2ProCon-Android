pluginManagement {
    repositories {
        google { content { includeGroupByRegex("com[.]android.*"); includeGroupByRegex("com[.]google.*"); includeGroupByRegex("androidx.*") } }
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google { content { includeGroupByRegex("androidx.*"); includeGroupByRegex("com[.]android.*"); includeGroupByRegex("com[.]google.*") } }
        mavenCentral()
    }
}
rootProject.name = "NS2ProCon-Android"
include(":app", ":protocol")
