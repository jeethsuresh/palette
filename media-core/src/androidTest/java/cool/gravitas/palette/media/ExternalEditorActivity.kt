package cool.gravitas.palette.media

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.*
import android.widget.*

/** Separate-UID integration fixture, shipped only in the instrumentation test APK. */
class ExternalEditorActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 32, 12, 12) }
        val status = TextView(this).apply { text = "No image received"; textSize = 16f }
        val preview = ImageView(this)
        val editor = object : EditText(this) {
            override fun onCreateInputConnection(info: EditorInfo): InputConnection? {
                val base = super.onCreateInputConnection(info) ?: return null
                info.contentMimeTypes = if (intent.getBooleanExtra("plain", false)) emptyArray() else arrayOf("image/png")
                return object : InputConnectionWrapper(base, false) {
                    override fun commitContent(content: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                        if (intent.getBooleanExtra("reject", false)) { status.text = "Image declined"; return false }
                        var permission = false
                        return try {
                            if (flags and InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0) { content.requestPermission(); permission = true }
                            val image = contentResolver.openInputStream(content.contentUri).use { BitmapFactory.decodeStream(it) } ?: return false
                            preview.setImageBitmap(image)
                            status.text = "Image received ${image.width}x${image.height} with URI permission"
                            true
                        } catch (error: Exception) { status.text = "Permission failure: ${error.javaClass.simpleName}"; false }
                        finally { if (permission) content.releasePermission() }
                    }
                }
            }
        }.apply {
            hint = "Receiver text"; contentDescription = "Receiver text"; setSingleLine()
            if (intent.getBooleanExtra("password", false)) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        root.addView(status); root.addView(editor); root.addView(preview, LinearLayout.LayoutParams(-1, 140)); setContentView(root)
        editor.requestFocus(); editor.postDelayed({ getSystemService(InputMethodManager::class.java).showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) }, 400)
    }
}
