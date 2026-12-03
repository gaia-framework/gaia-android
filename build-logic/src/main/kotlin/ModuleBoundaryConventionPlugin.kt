import org.gradle.api.DefaultTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

class ModuleBoundaryConventionPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.tasks.register("verifyModuleBoundaries", VerifyModuleBoundariesTask::class.java) {
            group = "verification"
            description = "Rejects transport, storage, provider, and Android imports from feature ViewModels."
            sources.from(
                project.fileTree("feature") {
                    include("*/src/main/**/*ViewModel.kt")
                    exclude("**/build/**")
                },
            )
            forbiddenPrefixes.convention(FORBIDDEN_PREFIXES)
        }
    }

    private companion object {
        val FORBIDDEN_PREFIXES =
            listOf(
                "android.content.",
                "androidx.compose.",
                "androidx.datastore.",
                "retrofit2.",
                "okhttp3.",
                "com.google.firebase.",
            )
    }
}

@CacheableTask
abstract class VerifyModuleBoundariesTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val forbiddenPrefixes: ListProperty<String>

    @TaskAction
    fun verify() {
        val violations =
            sources.files.mapNotNull { source ->
                forbiddenPrefixes.get().firstOrNull(source.readText()::contains)?.let { prefix ->
                    "${source.invariantSeparatorsPath} imports forbidden boundary '$prefix'."
                }
            }
        check(violations.isEmpty()) { violations.joinToString(System.lineSeparator()) }
    }
}
