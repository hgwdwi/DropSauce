package org.koitharu.kotatsu.legado

import java.io.IOException
import org.koitharu.kotatsu.search.domain.SearchFailure

/** Typed failure evidence; messages remain generic and never include response content or URLs. */
internal class LegadoSourceFailure(
    val reason: SearchFailure,
    message: String,
) : IOException(message) {
    companion object {
        fun http(code: Int, prefix: String = "HTTP "): LegadoSourceFailure =
            LegadoSourceFailure(SearchFailure.fromHttp(code), prefix + code)
    }
}
