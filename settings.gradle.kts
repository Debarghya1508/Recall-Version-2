pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "Recall"

include(":app")
include(":core:model")
include(":core:common")
include(":core:database")
include(":core:datastore")
include(":core:security")
include(":core:media")
include(":core:ai")
include(":core:retrieval")
include(":core:notifications")
include(":core:ui")
include(":feature:onboarding")
include(":feature:home")
include(":feature:ingestion")
include(":feature:search")
include(":feature:lens")
include(":feature:collections")
include(":feature:reminders")
include(":feature:ask")
include(":feature:memories")
include(":feature:clean")
include(":feature:settings")
