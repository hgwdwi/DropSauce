package org.koitharu.kotatsu.local.data.importer

import org.koitharu.kotatsu.local.data.isSupportedArchive

/** Metadata-only preflight: does not open document contents or grant persistent permissions. */
internal object LocalImportPreflight {
    const val MAX_FILES = 50
    const val MAX_NAME = 255

    enum class Kind { TXT, ARCHIVE, UNSUPPORTED, UNREADABLE, UNSAFE_NAME }

    fun classify(name: String?): Kind = when {
        name.isNullOrBlank() -> Kind.UNREADABLE
        !safeName(name) -> Kind.UNSAFE_NAME
        name.endsWith(".txt", ignoreCase = true) -> Kind.TXT
        isSupportedArchive(name) -> Kind.ARCHIVE
        else -> Kind.UNSUPPORTED
    }

    fun safeName(name: String): Boolean = name.length in 1..MAX_NAME &&
        name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.isISOControl() }

    fun supported(kind: Kind): Boolean = kind == Kind.TXT || kind == Kind.ARCHIVE
}
