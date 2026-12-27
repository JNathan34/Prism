// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.prism

import com.macedonga.visor.core.assistant.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

internal data class AccountCheck(val ok: Boolean, val message: String)

/** A read-only model listing. Never send a test prompt, conversation, audio or photo. */
internal suspend fun checkAccount(
    store: AssistantConfigStore,
    config: AssistantConfig,
    models: suspend (AssistantConfig) -> List<ModelInfo>,
): AccountCheck? {
    fun approved() = store.config.value == config && config.readyForVoice && store.allows(config.service)
    if (!approved()) return null
    val name = config.provider.label
    val result = try {
        val choices = withTimeout(10_000) { models(config) }
        val match = choices.any { it.id.removePrefix("models/") == config.answerModel.removePrefix("models/") }
        when {
            match -> AccountCheck(true, "$name lists your selected model. No question or photo was sent.")
            choices.isEmpty() -> AccountCheck(false, "$name returned no models. Check your account access.")
            else -> AccountCheck(false, "$name accepted the connection but didn’t list this model. Check the model under Advanced settings.")
        }
    } catch (_: TimeoutCancellationException) {
        AccountCheck(false, "$name took too long. Check your connection and try again.")
    } catch (e: CancellationException) {
        throw e
    } catch (e: ModelsError) {
        val message = when {
            e.why == Refusal.LIMIT -> "$name has reached its current usage limit. Try again later."
            e.why == Refusal.CREDIT -> "Check your billing balance with $name."
            e.why == Refusal.PLAN -> "Allow Prism to use your plan in ChatGPT’s usage settings."
            config.provider == Provider.CHATGPT && e.refused -> "Sign in to ChatGPT again."
            e.why == Refusal.KEY || e.refused -> "$name declined access. Check the saved key and its permissions."
            else -> "Couldn’t load models from $name. Try again later."
        }
        AccountCheck(false, message)
    } catch (_: Exception) {
        AccountCheck(false, "Couldn’t reach $name. Check the connection and try again.")
    }
    return result.takeIf { approved() }
}
