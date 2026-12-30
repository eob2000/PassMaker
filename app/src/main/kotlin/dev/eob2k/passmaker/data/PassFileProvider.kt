package dev.eob2k.passmaker.data

import android.net.Uri
import androidx.core.content.FileProvider
import dev.eob2k.passmaker.pkpass.PkpassWriter

/** Names the pkpass type itself: not every Android version maps the extension to it. */
class PassFileProvider : FileProvider() {
    override fun getType(uri: Uri): String = PkpassWriter.MIME
}
