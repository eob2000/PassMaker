package io.github.eob2000.passmaker.data

import android.net.Uri
import androidx.core.content.FileProvider
import io.github.eob2000.passmaker.pkpass.PkpassWriter

/** Names the pkpass type itself: not every Android version maps the extension to it. */
class PassFileProvider : FileProvider() {
    override fun getType(uri: Uri): String = PkpassWriter.MIME
}
