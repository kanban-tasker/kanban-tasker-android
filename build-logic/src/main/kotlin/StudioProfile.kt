import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties

data class AndroidReleaseVersion(val name: String, val code: Int) {
    companion object {
        fun parse(release: String): AndroidReleaseVersion {
            val version = Regex("""\{\s*"android"\s*:\s*"(\d+\.\d+\.\d+)\+([1-9]\d*)"\s*}""")
                .matchEntire(release.trim()) ?: error("Expected Android X.Y.Z+code in release-versions.json.")
            return AndroidReleaseVersion(version.groupValues[1], version.groupValues[2].toInt())
        }
    }
}

/** Explicit checkout-local opt-in. Only non-secret application metadata belongs in this file. */
class StudioProfile private constructor(private val fields: Map<String, String>) {
    val versionName = fields.getValue("KANBAN_VERSION_NAME")
    val versionCode = fields.getValue("KANBAN_VERSION_CODE").toInt()

    fun value(name: String): String = fields[name].orEmpty()

    /** null keeps the flavor default. An empty redirect disables an unregistered signer. */
    fun microsoftRedirectOverride(flavor: String, buildType: String?, directApk: Boolean): String? =
        when {
            flavor == "staging" && buildType == "debug" -> value("KANBAN_ENTRA_REDIRECT_URI_STAGING_LOCAL")
            flavor == "production" && buildType == "debug" -> ""
            flavor == "production" && directApk -> value("KANBAN_ENTRA_REDIRECT_URI_PRODUCTION_UPLOAD")
            else -> null
        }

    /** Match the certificate of the actual Studio upload key. Never read or export a private key. */
    fun signedFlavor(property: (String) -> String?, root: File): String {
        fun input(name: String) =
            requireNotNull(property("android.injected.signing.$name")?.takeIf { it.isNotBlank() }) {
                "Choose the existing upload keystore and alias in Android Studio."
            }

        val file = File(input("store.file"))
        require(file.isAbsolute && file.isFile && !file.canonicalFile.startsWith(root.canonicalFile)) {
            "Select the existing external keystore."
        }
        val alias = input("key.alias")
        val password = input("store.password").toCharArray()
        val fingerprint = try {
            val store = KeyStore.getInstance(file, password)
            require(store.isKeyEntry(alias))
            MessageDigest.getInstance("SHA-256").digest(store.getCertificate(alias).encoded)
                .joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            throw IllegalArgumentException("Could not verify the selected upload certificate.")
        } finally {
            password.fill('\u0000')
        }
        return authorize(fingerprint)
    }

    internal fun authorize(fingerprint: String): String {
        val target = listOf("STAGING", "PRODUCTION").singleOrNull {
            value("KANBAN_UPLOAD_SHA256_$it") == fingerprint
        } ?: error("The upload certificate does not match exactly one approved application.")
        val floor = maxOf(value("KANBAN_LAST_CODE_STAGING").toInt(), value("KANBAN_LAST_CODE_PRODUCTION").toInt())
        require(versionCode > floor && versionCode <= 2_100_000_000) {
            "Increase the Android version code in release-versions.json before signing."
        }
        return target.lowercase()
    }

    companion object {
        private val providerFields = listOf(
            "ENTRA_CLIENT_ID", "ENTRA_SCOPES", "ENTRA_REDIRECT_URI",
            "GOOGLE_SIGN_IN_ENABLED", "GOOGLE_SERVER_CLIENT_ID",
            "FIREBASE_APPLICATION_ID", "FIREBASE_PROJECT_ID", "FIREBASE_SENDER_ID",
        )
        private val allowed = buildSet {
            for (suffix in listOf("DEVELOPMENT", "STAGING", "PRODUCTION")) {
                providerFields.forEach { add("KANBAN_${it}_$suffix") }
                if (suffix != "DEVELOPMENT") {
                    add("KANBAN_UPLOAD_SHA256_$suffix")
                    add("KANBAN_LAST_CODE_$suffix")
                }
            }
            add("KANBAN_ENTRA_TENANT_ID")
            add("KANBAN_ENTRA_REDIRECT_URI_STAGING_LOCAL")
            add("KANBAN_ENTRA_REDIRECT_URI_PRODUCTION_UPLOAD")
        }

        fun load(root: File, environment: (String) -> String?): StudioProfile? {
            if (environment("BOARDS_OFFICIAL") != null ||
                !environment("CI").isNullOrBlank() || !environment("GITHUB_ACTIONS").isNullOrBlank()
            ) return null
            val local = root.resolve("local.properties")
            if (!local.isFile) return null
            val pointer = Properties().apply { local.inputStream().use(::load) }
                .getProperty("kanban.managedProfileDir") ?: return null
            val directory = File(pointer.trim())
            val path = directory.resolve("managed.properties").canonicalFile
            require(directory.isAbsolute && path.isFile && !path.startsWith(root.canonicalFile)) {
                "Set kanban.managedProfileDir to an absolute, external directory containing managed.properties."
            }
            val release = root.resolve("release-versions.json").readText()
            return parse(path.readText(), release)
        }

        fun firebaseRegistration(home: File, name: String): String? {
            require(name.matches(Regex("KANBAN_FIREBASE_API_KEY_(DEVELOPMENT|STAGING|PRODUCTION)")))
            val file = home.resolve("gradle.properties")
            if (!file.isFile) return null
            return Properties().apply { file.inputStream().use(::load) }.getProperty(name)
        }

        internal fun parse(contents: String, release: String): StudioProfile {
            val values = mutableMapOf<String, String>()
            contents.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith('#') }.forEach {
                val key = it.substringBefore('=')
                val value = it.substringAfter('=', "")
                require(key in allowed && value.matches(Regex("[a-zA-Z0-9/.+:=%_ -]+")) &&
                    values.put(key, value) == null
                ) { "Unknown, duplicate or malformed Android profile entry." }
            }
            require(values.keys == allowed) { "Incomplete Android profile." }
            for (target in listOf("DEVELOPMENT", "STAGING", "PRODUCTION")) {
                require(values["KANBAN_GOOGLE_SIGN_IN_ENABLED_$target"] == "true")
                val sender = values.getValue("KANBAN_FIREBASE_SENDER_ID_$target")
                require(sender.matches(Regex("[0-9]+")) &&
                    values.getValue("KANBAN_FIREBASE_APPLICATION_ID_$target").startsWith("1:$sender:android:")
                ) { "Firebase application and sender must match." }
                if (target != "DEVELOPMENT") {
                    require(values.getValue("KANBAN_UPLOAD_SHA256_$target").matches(Regex("[0-9a-f]{64}")))
                    require(values.getValue("KANBAN_LAST_CODE_$target").toInt() > 0)
                }
            }
            val version = AndroidReleaseVersion.parse(release)
            values["KANBAN_VERSION_NAME"] = version.name
            values["KANBAN_VERSION_CODE"] = version.code.toString()
            return StudioProfile(values)
        }
    }
}
