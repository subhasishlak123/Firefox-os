package org.geckoos

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.*
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate.*

const val PICK_FILE = 10

/** Without this, web pages get no alerts, dropdowns, logins or file uploads. */
class Prompts(private val activity: Activity) : GeckoSession.PromptDelegate {
    private var closer: () -> Unit = {}
    private var filePrompt: FilePrompt? = null
    private var fileResult: GeckoResult<PromptResponse>? = null

    private fun dialog(
        prompt: BasePrompt,
        build: (AlertDialog.Builder, (PromptResponse) -> Unit) -> Unit
    ): GeckoResult<PromptResponse> {
        if (activity.isFinishing || activity.isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        var done = false
        fun finish(r: PromptResponse) { if (!done) { done = true; result.complete(r) } }
        val builder = AlertDialog.Builder(activity)
        build(builder, ::finish)
        builder.setOnDismissListener { if (!done) finish(prompt.dismiss()) }
        val shown = builder.show()
        closer = { shown.dismiss() }
        return result
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt) =
        dialog(prompt) { b, _ -> b.setMessage(prompt.message).setPositiveButton("OK", null) }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt) = dialog(prompt) { b, done ->
        b.setMessage(prompt.message)
            .setPositiveButton("OK") { _, _ -> done(prompt.confirm(ButtonPrompt.Type.POSITIVE)) }
            .setNegativeButton("Cancel") { _, _ -> done(prompt.confirm(ButtonPrompt.Type.NEGATIVE)) }
    }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt) = dialog(prompt) { b, done ->
        val box = EditText(activity).apply { setText(prompt.defaultValue) }
        b.setMessage(prompt.message).setView(box)
            .setPositiveButton("OK") { _, _ -> done(prompt.confirm(box.text.toString())) }
            .setNegativeButton("Cancel", null)
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt) = dialog(prompt) { b, done ->
        val passwordOnly = prompt.authOptions.flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        val user = EditText(activity).apply { hint = "User name"; setText(prompt.authOptions.username) }
        val pass = EditText(activity).apply {
            hint = "Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        b.setTitle("Sign in").setMessage(prompt.message)
            .setView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                if (!passwordOnly) addView(user)
                addView(pass)
            })
            .setPositiveButton("Sign in") { _, _ ->
                done(if (passwordOnly) prompt.confirm(pass.text.toString())
                     else prompt.confirm(user.text.toString(), pass.text.toString()))
            }
            .setNegativeButton("Cancel", null)
    }

    /** <select> shown as a grid of chips. */
    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt) = dialog(prompt) { b, done ->
        fun flatten(c: Array<out ChoicePrompt.Choice>): List<ChoicePrompt.Choice> =
            c.flatMap { it.items?.let(::flatten) ?: listOf(it) }
        val choices = flatten(prompt.choices).filter { !it.separator && !it.disabled }
        val multiple = prompt.type == ChoicePrompt.Type.MULTIPLE
        val chips = choices.map { c ->
            val chip: Button = if (multiple) CheckBox(activity).apply { isChecked = c.selected }
                               else Button(activity).apply { isSelected = c.selected }
            chip.apply {
                text = if (!multiple && c.selected) "✓ ${c.label}" else c.label
                isAllCaps = false
                setTextColor(FG)
                background = activity.round(CARD)
                if (!multiple) setOnClickListener { done(prompt.confirm(c.id)); closer() }
            }
        }
        b.setTitle(prompt.message)
        b.setView(ScrollView(activity).apply { addView(activity.grid(2, chips)) })
        if (multiple) b.setPositiveButton("Done") { _, _ ->
            done(prompt.confirm(choices.indices
                .filter { (chips[it] as CheckBox).isChecked }
                .map { choices[it].id }.toTypedArray()))
        }
        b.setNegativeButton("Cancel", null)
    }

    override fun onPopupPrompt(session: GeckoSession, prompt: PopupPrompt) = dialog(prompt) { b, done ->
        b.setTitle("Open pop-up?").setMessage(prompt.targetUri)
            .setPositiveButton("Open") { _, _ -> done(prompt.confirm(AllowOrDeny.ALLOW)) }
            .setNegativeButton("Block") { _, _ -> done(prompt.confirm(AllowOrDeny.DENY)) }
    }

    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse> {
        fileResult?.let { old -> filePrompt?.let { old.complete(it.dismiss()) } }
        filePrompt = prompt
        val result = GeckoResult<PromptResponse>().also { fileResult = it }
        val intent = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, prompt.type == FilePrompt.Type.MULTIPLE)
        try {
            activity.startActivityForResult(intent, PICK_FILE)
        } catch (e: Exception) {
            fileChosen(null, null)
        }
        return result
    }

    fun fileChosen(single: Uri?, many: ClipData?) {
        val prompt = filePrompt ?: return
        val uris = many?.let { c -> Array(c.itemCount) { c.getItemAt(it).uri } }
            ?: single?.let { arrayOf(it) }
        fileResult?.complete(
            if (uris == null) prompt.dismiss()
            else if (prompt.type == FilePrompt.Type.MULTIPLE) prompt.confirm(activity, uris)
            else prompt.confirm(activity, uris[0]))
        filePrompt = null
        fileResult = null
    }
}
