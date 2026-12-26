import java.io.File
import javax.inject.Inject
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element

/**
 * Copies `composeResources` and adds the locale folders that Compose resources need to fall back on.
 *
 * Compose resources match the region exactly, then a folder without a region, then the default. They
 * never try a sibling region the way Android `R.string` does, so with only `values-de-rDE` present
 * `de-AT` renders in English. Weblate owns the source folder names, so the missing folders are
 * generated here instead of being renamed or copied by hand (ADR-0019).
 */
@CacheableTask
abstract class GenerateLocaleFallbacksTask : DefaultTask() {
    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDir: DirectoryProperty

    /** Source folder qualifier (`de-rDE`) to the qualifiers generated from it (`de`). */
    @get:Input
    abstract val fallbacks: MapProperty<String, List<String>>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val source = sourceDir.get().asFile
        val output = outputDir.get().asFile
        fileSystem.sync {
            from(source)
            into(output)
        }

        val table = fallbacks.get()
        // Languages with several source folders (zh-rCN and zh-rTW). A string missing from one of them
        // would otherwise resolve to the other script through the generated `values-zh`.
        val sharedLanguages = table.keys.groupingBy { it.language() }.eachCount().filterValues { it > 1 }.keys
        table.forEach { (from, targets) ->
            val folder = output.resolve("values-$from")
            require(folder.isDirectory) { "Locale fallback source values-$from does not exist in $source." }
            if (from.language() in sharedLanguages) {
                folder.fillMissingFrom(output.resolve("values/strings.xml"))
            }
            targets.forEach { target ->
                val copy = output.resolve("values-$target")
                require(!copy.exists()) {
                    "values-$target already exists in $source: remove it from the locale fallback table."
                }
                folder.copyRecursively(copy)
            }
        }
    }

    private fun String.language() = substringBefore('-')

    /** Writes the default text of every string this folder lacks to `strings_untranslated.xml`. */
    private fun File.fillMissingFrom(defaults: File) {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val translated = builder.parse(resolve("strings.xml")).documentElement.entries().map { it.getAttribute("name") }.toSet()
        val missing = builder.parse(defaults).documentElement.entries().filter { it.getAttribute("name") !in translated }
        if (missing.isEmpty()) return

        val document = builder.newDocument()
        val root = document.appendChild(document.createElement("resources"))
        missing.forEach { root.appendChild(document.importNode(it, true)) }
        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "utf-8")
            transform(DOMSource(document), StreamResult(resolve("strings_untranslated.xml")))
        }
    }

    private fun Element.entries(): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()
}
