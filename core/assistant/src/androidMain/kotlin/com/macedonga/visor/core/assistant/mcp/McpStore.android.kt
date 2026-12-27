package com.macedonga.visor.core.assistant.mcp

import android.content.Context
import com.macedonga.visor.core.assistant.protectedPreferences

fun McpStore(context: Context): McpStore = McpStore(protectedPreferences(context, "mcp"))
