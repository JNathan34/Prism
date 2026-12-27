package com.macedonga.visor.core.assistant

import android.content.Context

fun AssistantConfigStore(context: Context): AssistantConfigStore =
    AssistantConfigStore(protectedPreferences(context, "assistant"))
