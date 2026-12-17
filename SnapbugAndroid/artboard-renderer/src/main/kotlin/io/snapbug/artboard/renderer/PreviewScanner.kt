package io.snapbug.artboard.renderer

import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.io.File

/** Параметры одной аннотации `@Preview`. Значения по умолчанию — как у самой аннотации. */
data class PreviewParams(
    val name: String? = null,
    val group: String? = null,
    val widthDp: Int = -1,
    val heightDp: Int = -1,
    val locale: String? = null,
    val uiMode: Int = 0,
    val showBackground: Boolean = false,
    val backgroundColor: Long = 0,
) {
    /** `Configuration.UI_MODE_NIGHT_YES` в `uiMode`. */
    val isNight: Boolean get() = uiMode and UI_MODE_NIGHT_MASK == UI_MODE_NIGHT_YES

    private companion object {
        const val UI_MODE_NIGHT_MASK = 0x30
        const val UI_MODE_NIGHT_YES = 0x20
    }
}

/** Найденная функция превью и всё, что о ней известно без загрузки класса. */
data class PreviewMethod(
    /** Имя класса через точку: `com.app.ui.LoginPreviewsKt`. */
    val className: String,
    val methodName: String,
    val descriptor: String,
    val isStatic: Boolean,
    /** Параметры до `Composer` — у обычного превью их нет. */
    val valueParameters: Int,
    val sourceFile: String?,
    val line: Int?,
    val previews: List<PreviewParams>,
    /** `@PreviewParameter` на единственном параметре превью; null — параметра нет или он без провайдера. */
    val parameter: PreviewParameterRef? = null,
)

/** Провайдер значений `@PreviewParameter`: класс через точку и `limit` аннотации. */
data class PreviewParameterRef(val providerClass: String, val limit: Int = Int.MAX_VALUE)

private val PREVIEW_PARAMETER_DESCRIPTORS = setOf(
    "Landroidx/compose/ui/tooling/preview/PreviewParameter;",
    "Lorg/jetbrains/compose/ui/tooling/preview/PreviewParameter;",
)

private const val COMPOSER = "Landroidx/compose/runtime/Composer;"

/** Аннотации превью: androidx (Android и Compose Multiplatform ≥ 1.10) и старая desktop-версия JetBrains. */
private val PREVIEW_DESCRIPTORS = setOf(
    "Landroidx/compose/ui/tooling/preview/Preview;",
    "Lorg/jetbrains/compose/ui/tooling/preview/Preview;",
)
private val PREVIEW_CONTAINERS = setOf(
    "Landroidx/compose/ui/tooling/preview/Preview\$Container;",
    "Lorg/jetbrains/compose/ui/tooling/preview/Preview\$Container;",
)

/**
 * Ищет превью в каталогах class-файлов модуля. Классы не загружаются: аннотация `@Preview` хранится
 * с retention BINARY и через reflection не видна, а ASM читает её из файла.
 *
 * [annotationBytes] отдаёт байты класса аннотации по internal name — для мультипревью
 * (своя аннотация, помеченная `@Preview`). null — класс не найден, аннотация пропускается.
 */
class PreviewScanner(private val annotationBytes: (String) -> ByteArray?) {
    private val multipreviewCache = HashMap<String, List<PreviewParams>>()

    fun scan(classDirs: List<File>): List<PreviewMethod> = classDirs
        .filter(File::isDirectory)
        .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.name.endsWith(".class") } }
        .sortedBy { it.path }
        .flatMap { scanClass(it.readBytes()) }

    fun scanClass(bytes: ByteArray): List<PreviewMethod> {
        val found = mutableListOf<PreviewMethod>()
        ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            var className = ""
            var sourceFile: String? = null

            override fun visit(v: Int, access: Int, name: String, sig: String?, sup: String?, ifs: Array<out String>?) {
                className = name.replace('/', '.')
            }

            override fun visitSource(source: String?, debug: String?) {
                sourceFile = source
            }

            override fun visitMethod(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                exceptions: Array<out String>?,
            ): MethodVisitor? {
                // Синтетические мосты и лямбды компилятора превью не бывают.
                if (access and Opcodes.ACC_SYNTHETIC != 0 || '$' in name) return null
                val previews = mutableListOf<PreviewParams>()
                var firstLine: Int? = null
                val parameters = HashMap<Int, PreviewParameterRef>()
                return object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitParameterAnnotation(parameter: Int, desc: String, visible: Boolean): AnnotationVisitor? =
                        if (desc in PREVIEW_PARAMETER_DESCRIPTORS) ParameterVisitor { parameters[parameter] = it } else null

                    override fun visitAnnotation(desc: String, visible: Boolean): AnnotationVisitor? = when (desc) {
                        in PREVIEW_DESCRIPTORS -> ParamsVisitor { previews += it }
                        in PREVIEW_CONTAINERS -> ContainerVisitor { previews += it }
                        else -> {
                            previews += multipreview(Type.getType(desc).internalName, depth = 0)
                            null
                        }
                    }

                    override fun visitLineNumber(line: Int, start: Label?) {
                        if (firstLine == null || line < firstLine!!) firstLine = line
                    }

                    override fun visitEnd() {
                        if (previews.isEmpty()) return
                        val params = Type.getArgumentTypes(descriptor).map { it.descriptor }
                        val composerAt = params.indexOf(COMPOSER)
                        // Без Composer это не composable-функция: аннотацию повесили не туда.
                        if (composerAt < 0) return
                        found += PreviewMethod(
                            className = className,
                            methodName = name,
                            descriptor = descriptor,
                            isStatic = access and Opcodes.ACC_STATIC != 0,
                            valueParameters = composerAt,
                            sourceFile = sourceFile,
                            line = firstLine,
                            previews = previews.toList(),
                            parameter = parameters[0]?.takeIf { composerAt == 1 },
                        )
                    }
                }
            }
        }, ClassReader.SKIP_FRAMES)
        return found
    }

    /** Аннотация, сама помеченная `@Preview`, раскрывается в её превью. Глубина ограничена от циклов. */
    private fun multipreview(internalName: String, depth: Int): List<PreviewParams> {
        if (depth > 3 || internalName.startsWith("java/") || internalName.startsWith("kotlin/")) return emptyList()
        multipreviewCache[internalName]?.let { return it }
        multipreviewCache[internalName] = emptyList()
        val bytes = annotationBytes(internalName) ?: return emptyList()
        val result = mutableListOf<PreviewParams>()
        ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitAnnotation(desc: String, visible: Boolean): AnnotationVisitor? = when (desc) {
                in PREVIEW_DESCRIPTORS -> ParamsVisitor { result += it }
                in PREVIEW_CONTAINERS -> ContainerVisitor { result += it }
                else -> {
                    result += multipreview(Type.getType(desc).internalName, depth + 1)
                    null
                }
            }
        }, ClassReader.SKIP_CODE or ClassReader.SKIP_FRAMES)
        multipreviewCache[internalName] = result
        return result
    }

    private class ParamsVisitor(private val done: (PreviewParams) -> Unit) : AnnotationVisitor(Opcodes.ASM9) {
        private var p = PreviewParams()

        override fun visit(name: String?, value: Any?) {
            p = when (name) {
                "name" -> p.copy(name = value as? String)
                "group" -> p.copy(group = value as? String)
                "widthDp" -> p.copy(widthDp = (value as? Int) ?: -1)
                "heightDp" -> p.copy(heightDp = (value as? Int) ?: -1)
                "locale" -> p.copy(locale = value as? String)
                "uiMode" -> p.copy(uiMode = (value as? Int) ?: 0)
                "showBackground" -> p.copy(showBackground = value as? Boolean ?: false)
                "backgroundColor" -> p.copy(backgroundColor = (value as? Long) ?: 0)
                else -> p
            }
        }

        override fun visitEnd() = done(p)
    }

    private class ParameterVisitor(private val done: (PreviewParameterRef) -> Unit) : AnnotationVisitor(Opcodes.ASM9) {
        private var provider: String? = null
        private var limit = Int.MAX_VALUE

        override fun visit(name: String?, value: Any?) {
            when (name) {
                "provider" -> provider = (value as? Type)?.className
                "limit" -> limit = (value as? Int) ?: Int.MAX_VALUE
            }
        }

        override fun visitEnd() {
            provider?.let { done(PreviewParameterRef(it, limit)) }
        }
    }

    /** `@Repeatable` складывает несколько `@Preview` в массив `value` контейнера. */
    private class ContainerVisitor(private val done: (PreviewParams) -> Unit) : AnnotationVisitor(Opcodes.ASM9) {
        override fun visitArray(name: String?): AnnotationVisitor = object : AnnotationVisitor(Opcodes.ASM9) {
            override fun visitAnnotation(name: String?, descriptor: String?): AnnotationVisitor = ParamsVisitor(done)
        }
    }
}
