package dev.drawablepreview

/** Resource folder kinds this plugin previews. */
enum class DrawableKind(val folderPrefix: String) {
    DRAWABLE("drawable"),
    MIPMAP("mipmap");

    companion object {
        fun fromTypeName(name: String): DrawableKind? = when (name) {
            "drawable" -> DRAWABLE
            "mipmap" -> MIPMAP
            else -> null
        }

        /** `drawable`, `drawable-xxhdpi`, `mipmap-anydpi-v26`, ... */
        fun fromFolderName(folderName: String): DrawableKind? {
            val type = folderName.substringBefore('-')
            return fromTypeName(type)
        }
    }
}

/** How the file content has to be decoded. */
enum class FileFormat { BITMAP, XML }

/** A drawable/mipmap resource file, described only by its path. */
data class ResourceFile(
    val kind: DrawableKind,
    /** Folder qualifiers without the type, e.g. `["night", "xxhdpi"]`. */
    val qualifiers: List<String>,
    /** Resource name, e.g. `ic_launcher` for `ic_launcher.webp` or `bg.9.png`. */
    val name: String,
    val format: FileFormat,
    val isNinePatch: Boolean,
)

/** A reference to a drawable/mipmap resource found in code or XML. */
data class ResourceRef(val kind: DrawableKind, val name: String, val namespace: String? = null) {
    /** `@android:drawable/...` points to the framework, which this plugin does not preview. */
    val isFramework: Boolean get() = namespace == "android"
}

/** Pure parsing helpers; no IntelliJ dependencies so they can be unit tested directly. */
object ResourceNames {
    private val BITMAP_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")

    /** Matches the qualifier text right before a completed identifier: `R.drawable.`, `com.foo.R.mipmap.`. */
    private val CODE_QUALIFIER = Regex("""(?:^|[^\w$.])((?:[A-Za-z_][\w]*\s*\.\s*)*)R\s*\.\s*(drawable|mipmap)\s*\.\s*$""")

    /** `@drawable/name`, `@+drawable/name`, `@com.lib:mipmap/name`, `@android:drawable/name`. */
    private val XML_REFERENCE = Regex("""^@\+?(?:([\w.]+):)?(drawable|mipmap)/([\w.]+)$""")

    /**
     * Parses a file path such as `.../res/drawable-xxhdpi/ic_star.png`.
     * Returns `null` if the file is not a previewable drawable/mipmap file.
     */
    fun parseResourceFile(folderName: String, fileName: String): ResourceFile? {
        val kind = DrawableKind.fromFolderName(folderName) ?: return null
        val qualifiers = folderName.split('-').drop(1).filter { it.isNotEmpty() }
        val lower = fileName.lowercase()
        val isNinePatch = lower.endsWith(".9.png")
        val (name, format) = when {
            isNinePatch -> fileName.dropLast(".9.png".length) to FileFormat.BITMAP
            else -> {
                val dot = fileName.lastIndexOf('.')
                if (dot <= 0) return null
                val ext = lower.substring(dot + 1)
                val format = when (ext) {
                    in BITMAP_EXTENSIONS -> FileFormat.BITMAP
                    "xml" -> FileFormat.XML
                    else -> return null
                }
                fileName.substring(0, dot) to format
            }
        }
        if (name.isEmpty()) return null
        return ResourceFile(kind, qualifiers, name, format, isNinePatch)
    }

    /**
     * Given the text before the identifier being completed (identifier prefix already removed),
     * returns the resource kind when it ends with `R.drawable.` or `R.mipmap.` (any package prefix).
     */
    fun parseCodeQualifier(textBeforeIdentifier: CharSequence): DrawableKind? {
        // Look only at a bounded tail: qualified names are short and regexes on whole files are wasteful.
        val tail = textBeforeIdentifier.subSequence(maxOf(0, textBeforeIdentifier.length - 256), textBeforeIdentifier.length)
        val match = CODE_QUALIFIER.find(tail) ?: return null
        // `android.R.drawable.x` is a framework resource: never resolve it against app resources.
        if (match.groupValues[1].filterNot(Char::isWhitespace) == "android.") return null
        return DrawableKind.fromTypeName(match.groupValues[2])
    }

    /** Strips the identifier being typed at [offset] and returns the text before it. */
    fun textBeforeIdentifier(text: CharSequence, offset: Int): CharSequence {
        var start = offset.coerceIn(0, text.length)
        while (start > 0 && Character.isJavaIdentifierPart(text[start - 1])) start--
        return text.subSequence(0, start)
    }

    /** Parses an XML resource reference / completion lookup string such as `@drawable/ic_star`. */
    fun parseXmlReference(value: String): ResourceRef? {
        val match = XML_REFERENCE.matchEntire(value.trim()) ?: return null
        val kind = DrawableKind.fromTypeName(match.groupValues[2]) ?: return null
        val namespace = match.groupValues[1].ifEmpty { null }
        return ResourceRef(kind, match.groupValues[3], namespace)
    }
}
