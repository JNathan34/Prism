package com.macedonga.visor.core.assistant

import android.content.Context

fun ChatGptPlan(context: Context, store: AssistantConfigStore): ChatGptPlan =
    ChatGptPlan(protectedPreferences(context, "chatgpt_plan"), store, OpenAiIdentity::verify)
