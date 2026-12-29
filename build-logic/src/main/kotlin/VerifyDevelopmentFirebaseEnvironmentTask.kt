import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

abstract class VerifyDevelopmentFirebaseEnvironmentTask : DefaultTask() {
    @get:Input
    abstract val expectedProject: Property<String>

    @get:Input
    abstract val configuredProject: Property<String>

    @get:Input
    abstract val applicationId: Property<String>

    @get:Input
    abstract val apiKeyConfigured: Property<Boolean>

    @get:Input
    abstract val senderId: Property<String>

    @get:Input
    abstract val stagingProject: Property<String>

    @get:Input
    abstract val productionProject: Property<String>

    @TaskAction
    fun verify() {
        val expected = expectedProject.get()
        val configured = configuredProject.get()
        if (configured != expected) {
            throw GradleException("Development Firebase must use '$expected', but found '$configured'.")
        }
        val missing =
            listOf(
                "KANBAN_FIREBASE_APPLICATION_ID_DEVELOPMENT" to applicationId.get(),
                "KANBAN_FIREBASE_SENDER_ID_DEVELOPMENT" to senderId.get(),
            ).filter { (_, value) -> value.isBlank() }.map { (name, _) -> name }
        val missingWithApiKey =
            if (apiKeyConfigured.get()) missing else missing + "KANBAN_FIREBASE_API_KEY_DEVELOPMENT"
        if (missingWithApiKey.isNotEmpty()) {
            throw GradleException("Development Firebase values are missing: ${missingWithApiKey.joinToString()}.")
        }
        if (stagingProject.get() == expected || productionProject.get() == expected) {
            throw GradleException("Development Firebase project leaked into staging or production configuration.")
        }
    }
}
