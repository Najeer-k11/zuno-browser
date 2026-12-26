package com.zuno.browser.browser

import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BeforeUnloadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PopupPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.RepostConfirmPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt

/** A web-content prompt waiting for the Compose layer to answer it. */
class PromptRequest(val prompt: BasePrompt, private val result: GeckoResult<PromptResponse>) {
    // Track completion HERE, not via prompt.isComplete: Gecko's confirm()/dismiss() mark the
    // prompt complete themselves before returning the response, so checking isComplete after
    // building the response is always true — the GeckoResult then never completes and the
    // page silently never receives the answer (e.g. a <select> choice that does nothing).
    private var done = false

    fun complete(response: PromptResponse) {
        if (done) return
        done = true
        result.complete(response)
    }

    fun dismiss() {
        if (done) return
        done = true
        result.complete(prompt.dismiss())
    }
}

/** Routes Gecko prompts into [BrowserStore.prompt]; unsupported kinds fall back to Gecko defaults. */
class Prompts(private val store: BrowserStore) : GeckoSession.PromptDelegate {
    private fun show(prompt: BasePrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        store.prompt?.dismiss()
        store.prompt = PromptRequest(prompt, result)
        return result
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt) = show(prompt)
    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt) = show(prompt)
    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt) = show(prompt)
    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt) = show(prompt)
    // Without these overrides GeckoView's defaults return null (= instant cancel), which makes
    // <input type=color>, date/time inputs and HTTP-auth dialogs dead on tap.
    override fun onColorPrompt(session: GeckoSession, prompt: ColorPrompt) = show(prompt)
    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt) = show(prompt)
    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt) = show(prompt)
    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt) = show(prompt)
    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: RepostConfirmPrompt) = show(prompt)

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: BeforeUnloadPrompt): GeckoResult<PromptResponse> =
        GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

    /** Called only for popups without a user gesture; those stay blocked. */
    override fun onPopupPrompt(session: GeckoSession, prompt: PopupPrompt): GeckoResult<PromptResponse> =
        GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
}
